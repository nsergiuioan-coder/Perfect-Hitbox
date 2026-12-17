package perfecthitbox.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Matrix4f;
import perfecthitbox.Assembler;
import perfecthitbox.RenderPass;
import perfecthitbox.Surface;

/** One instance per renderer invocation. No cross-entity or cross-frame buffers. */
@EventBusSubscriber(modid = "perfecthitbox", value = Dist.CLIENT)
public final class Capture implements MultiBufferSource {
    public record Sample(UUID id, long frame, float partial, Optional<Surface> surface,
                         int vertices, List<String> passes, boolean ambiguous, boolean invalid,
                         long startedNs, long finishedNs) {}

    private static long currentFrame;
    private static Consumer<Sample> observer;
    private final UUID id;
    private final long frame;
    private final long startedNs = System.nanoTime();
    private ShadowPick.Placement placement;
    private static final LinkedHashMap<UUID, Assembler.Layout> sizes = new LinkedHashMap<>();
    private Assembler.Batch batch;
    private final List<VertexTap> taps = new ArrayList<>();
    private Preload.Frame prepared;
    private boolean raw;
    private VertexTap provisional;
    private Preload.Frame provisionalPose;
    private int provisionalIndex, provisionalCount, nonSkipped;
    private boolean provisionalRaw;
    private final List<String> passes = observer==null ? null : new ArrayList<>();
    private MultiBufferSource delegate;
    private final Matrix4f inverse = new Matrix4f();
    private int vertices;
    private boolean invalid, ambiguous;

    private static final boolean DIAGNOSTICS=Boolean.getBoolean("perfecthitbox.diagnostics")
        || !Boolean.parseBoolean(System.getProperty("perfecthitbox.resample","true"));
    public static boolean tracking(){return DIAGNOSTICS || observer!=null;}
    @SubscribeEvent public static void onFrame(RenderFrameEvent.Pre event) {
        DebugMesh.beginFrame();
        if(!tracking()){currentFrame++;return;}
        Preload.startFrame();
        ShadowPick.start(++currentFrame);
    }
    @SubscribeEvent public static void onEnd(RenderFrameEvent.Post event) { if(tracking())ShadowPick.finish(); }
    public static long frame() { return currentFrame; }
    static void forget(UUID id) { sizes.remove(id); }
    static void resetSizes() { sizes.clear(); }
    public static void observe(Consumer<Sample> listener) { observer = listener; }

    private Capture(UUID id, long frame) {
        this.id = id;
        this.frame = frame;
    }

    public static Capture begin(UUID id, long frame) { return new Capture(id, frame); }

    public void attach(MultiBufferSource source, PoseStack stack) {
        // A nested dispatcher invocation must never leak into its parent's geometry.
        delegate = source instanceof Capture parent ? parent.delegate : source;
        try {
            // At dispatch the pose already includes camera-relative translation.
            // Remove this basis once, leaving the renderer's model transforms intact.
            placement = ShadowPick.placement(id, stack.last().pose());
            inverse.set(stack.last().pose()).invert();
            if (!inverse.isFinite()) invalid = true;
        } catch (RuntimeException error) {
            invalid = true;
        }
    }

    // Match exact types. A modded subclass may render physical geometry of its own.
    private static final Set<Class<?>> DECORATIONS = Set.of(
        ArrowLayer.class, BeeStingerLayer.class, BreezeEyesLayer.class, BreezeWindLayer.class,
        CapeLayer.class, CarriedBlockLayer.class, CatCollarLayer.class, CreeperPowerLayer.class,
        CrossedArmsItemLayer.class, CustomHeadLayer.class, Deadmau5EarsLayer.class,
        DolphinCarryingItemLayer.class, ElytraLayer.class, EnderEyesLayer.class, FoxHeldItemLayer.class,
        HorseArmorLayer.class, HorseMarkingLayer.class, HumanoidArmorLayer.class,
        IronGolemCrackinessLayer.class, IronGolemFlowerLayer.class, ItemInHandLayer.class,
        LlamaDecorLayer.class, PandaHoldsItemLayer.class, ParrotOnShoulderLayer.class,
        PhantomEyesLayer.class, PlayerItemInHandLayer.class, SaddleLayer.class, SkeletonClothingLayer.class,
        SpiderEyesLayer.class, SpinAttackEffectLayer.class, TropicalFishPatternLayer.class,
        VillagerProfessionLayer.class, WardenEmissiveLayer.class, WitchItemLayer.class,
        WitherArmorLayer.class, WolfArmorLayer.class, WolfCollarLayer.class);

    @Override public VertexConsumer getBuffer(RenderType type) { return buffer(type, RenderPass.BODY, true); }

    static RenderPass layerKind(RenderLayer<?, ?> layer) {
        if (layer.getClass() == SheepFurLayer.class) return RenderPass.BODY;
        return DECORATIONS.contains(layer.getClass()) ? RenderPass.SKIP : RenderPass.AMBIGUOUS;
    }

    public MultiBufferSource layer(RenderLayer<?, ?> layer) {
        RenderPass kind = layerKind(layer);
        // An inactive layer may render nothing. Mark ambiguity only on a real request.
        MultiBufferSource geometry = type -> buffer(type, kind, false);
        return kind == RenderPass.AMBIGUOUS ? new LayerBuffers(geometry, delegate) : geometry;
    }

    private VertexConsumer buffer(RenderType type, RenderPass layer, boolean root) {
        VertexConsumer original = delegate.getBuffer(type);
        if (invalid) return original;
        try {
            RenderPass kind = RenderPass.classify(type.name, layer);
            var mode = switch (type.mode()) {
                case QUADS -> Assembler.Mode.QUADS;
                case TRIANGLES -> Assembler.Mode.TRIANGLES;
                default -> null;
            };
            if (kind == RenderPass.BODY && (mode == null || type.format() != DefaultVertexFormat.NEW_ENTITY))
                kind = RenderPass.AMBIGUOUS;
            if (passes!=null) passes.add(type.name + "/" + kind);
            if (kind!=RenderPass.SKIP) nonSkipped++;
            if (Preload.enabled() && nonSkipped==1 && kind==RenderPass.AMBIGUOUS &&
                    RenderPass.provisional(type.name,layer,root,
                        mode==Assembler.Mode.QUADS && type.format()==DefaultVertexFormat.NEW_ENTITY)) {
                if (passes!=null) provisionalIndex=passes.size()-1;
                provisional=new VertexTap(original,this,mode,-1);
                return provisional;
            }
            if (kind == RenderPass.AMBIGUOUS) ambiguous = true;
            if (kind == RenderPass.BODY) {
                var tap = new VertexTap(original, this, mode, taps.size());
                taps.add(tap);
                if (batch != null) tap.stream = batch.open(mode);
                return tap;
            }
        } catch (RuntimeException error) {
            invalid = true;
        }
        return original;
    }

    void invalidate() { invalid=true; }

    boolean offer(Preload.Shape shape, Matrix4f pose, int pass, int count) {
        if (invalid || raw || !inverse.isAffine()) return false;
        if (pass<0) {
            if (nonSkipped!=1 || provisionalRaw) return false;
            if ((provisionalCount+=count)>1048576) { invalid=true; return false; }
            if (provisionalPose==null) provisionalPose=new Preload.Frame(inverse);
            provisionalPose.add(shape,pose,0);
            return true;
        }
        if ((vertices += count)>1048576) { invalid=true; return false; }
        if (prepared==null) {
            prepared=new Preload.Frame(inverse);
            if (placement!=null && passes==null && observer==null) ShadowPick.aim(placement,prepared);
        }
        prepared.add(shape,pose,pass);
        return true;
    }

    private void materialize() {
        if (batch!=null) return;
        batch=new Assembler.Batch(sizes.get(id));
        for (VertexTap tap:taps) tap.stream=batch.open(tap.mode);
        if (prepared!=null) prepared.emit(taps);
    }

    void accept(VertexTap tap, float x, float y, float z) {
        if (invalid) return;
        if (tap==provisional) { provisionalRaw=true; return; }
        try {
            if (++vertices > 1048576) {
                invalid = true;
                return;
            }
            raw=true;
            materialize();
            tap.stream.accept(
                inverse.m00()*x + inverse.m10()*y + inverse.m20()*z + inverse.m30(),
                inverse.m01()*x + inverse.m11()*y + inverse.m21()*z + inverse.m31(),
                inverse.m02()*x + inverse.m12()*y + inverse.m22()*z + inverse.m32());
        } catch (RuntimeException error) {
            invalid = true;
        }
    }

    public Optional<Surface> end() {
        if (invalid || taps.isEmpty()) return Optional.empty();
        try {
            materialize();
            Surface surface = batch.finish();
            sizes.put(id, batch.layout());
            if (sizes.size() > 512) sizes.pollFirstEntry();
            if (surface.faceCount() > 0) return Optional.of(surface);
        } catch (RuntimeException error) {
            invalid = true;
        }
        return Optional.empty();
    }

    public Preload.Prepared prepare(net.minecraft.client.renderer.entity.EntityRenderer<?> renderer,
                                    net.minecraft.world.entity.Entity entity, float partial, Matrix4f dispatch) {
        if (!Preload.hasAdapters() || observer!=null || invalid || placement==null) return null;
        try {
            if (placement.state()!=ShadowPick.Status.READY) return null;
            return Preload.prepare(renderer,entity,partial,dispatch);
        } catch (RuntimeException | LinkageError error) {
            Preload.failed();
            return null;
        }
    }

    public void publishPrepared(float partial, Preload.Prepared pose) {
        prepared=new Preload.Frame(pose);
        publish(partial);
    }

    public void publish(float partial) {
        try {
            if (provisional!=null) {
                provisional.end();
                if (RenderPass.acceptProvisional(nonSkipped,
                        provisionalPose!=null && !provisionalPose.empty(), provisionalRaw || raw, invalid || ambiguous)) {
                    prepared=provisionalPose;
                    vertices=provisionalCount;
                    taps.add(provisional);
                    if (passes!=null) passes.set(provisionalIndex,"entity_translucent/BODY");
                    Preload.translucent();
                } else ambiguous=true;
            }
            for (VertexTap tap:taps) tap.end();
            boolean fast=prepared!=null && !raw;
            boolean output=observer!=null;
            var surface=fast && !output ? Optional.<Surface>empty() : end();
            Preload.report(prepared!=null,raw,output);
            Sample sample = new Sample(id, frame, partial, surface, vertices, passes==null ? List.of() : List.copyOf(passes),
                ambiguous, invalid, startedNs, System.nanoTime());
            if (placement != null) ShadowPick.publish(placement, sample, prepared, raw);
            if (output) observer.accept(sample);
        } catch (RuntimeException error) {
            LogUtils.getLogger().warn("Discarding failed geometry observation", error);
        }
    }
}

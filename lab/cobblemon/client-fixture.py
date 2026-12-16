from swarm import *
u=(auto/'lab/fixture/Universal.java').read_text()
draw=u[u.index('                List<Sink> sinks'):u.index('                var start=new Vec(')]
src=u[:u.index('    private Map<String,Object> probe')].replace('private boolean started, done;','private volatile boolean started, done;')
src+=(root/'SpeciesLab.java').read_text().replace('//RENDER',draw)
if os.getenv("MATCH_NBT"):
 src=src.replace("var lookup=PoseSync.class.getDeclaredMethod", """var variant=Variants.class.getDeclaredMethod("lookup",Mob.class,PoseProfile.class);
        variant.setAccessible(true);
        var lookup=PoseSync.class.getDeclaredMethod""").replace("bits.toString(),profile","bits.toString(),variant.invoke(null,mob,null)!=null")
 src=src.replace("private volatile List<Trial> current;", "private volatile List<Trial> current; private final List<String> saves=new ArrayList<>();")
 src=src.replace("double w=mob.getBbWidth(),h=mob.getBbHeight();\n                    StringBuilder bits", """saves.add(name+" "+mob.saveWithoutId(new net.minecraft.nbt.CompoundTag()).toString());
                    double w=mob.getBbWidth(),h=mob.getBbHeight();
                    StringBuilder bits""")
 src=src.replace('Files.writeString(Path.of("universal.json"),"{}");','Files.write(Path.of("entities.snbt"),saves);Files.writeString(Path.of("universal.json"),"{}");')
run(src,os.getenv('SPECIES_OUT','species'),620)

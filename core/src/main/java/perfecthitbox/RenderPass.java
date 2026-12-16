package perfecthitbox;

public enum RenderPass {
    BODY, SKIP, AMBIGUOUS;

    /** Render type alone cannot distinguish every translucent body from an effect. */
    public static RenderPass classify(String name, RenderPass layer) {
        if (layer != BODY) return layer;
        return switch (name) {
            case "entity_solid", "entity_cutout", "entity_cutout_no_cull",
                 "entity_cutout_no_cull_z_offset", "entity_smooth_cutout" -> BODY;
            case "beacon_beam", "entity_translucent_emissive", "entity_decal", "eyes",
                 "armor_cutout_no_cull", "entity_shadow", "leash", "outline",
                 "entity_glint", "entity_glint_direct", "text", "text_background" -> SKIP;
            default -> AMBIGUOUS;
        };
    }
}

package perfecthitbox;

public enum RenderPass {
    BODY, SKIP, AMBIGUOUS;

    /** A provisional pass stays separate from ordinary body geometry until
     * the complete draw has proved it contains only prepared cubes. */
    public static boolean provisional(String name, RenderPass layer, boolean root, boolean entityQuads) {
        return root && layer==BODY && entityQuads && "entity_translucent".equals(name);
    }

    public static boolean acceptProvisional(int nonSkipped, boolean prepared, boolean raw, boolean invalid) {
        return nonSkipped==1 && prepared && !raw && !invalid;
    }

    /** Render type alone cannot distinguish every translucent body from an effect. */
    public static RenderPass classify(String name, RenderPass layer) {
        if (layer != BODY) return layer;
        return switch (name) {
            case "entity_solid", "entity_cutout", "entity_cutout_no_cull",
                 "entity_cutout_no_cull_z_offset", "entity_smooth_cutout" -> BODY;
            case "beacon_beam", "entity_translucent_emissive", "entity_decal", "eyes",
                 "armor_cutout_no_cull", "entity_shadow", "leash", "outline",
                 "entity_glint", "entity_glint_direct", "glint", "glint_direct",
                 "glint_translucent", "text", "text_background" -> SKIP;
            default -> AMBIGUOUS;
        };
    }
}

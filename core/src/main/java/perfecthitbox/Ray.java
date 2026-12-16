package perfecthitbox;

/** Direction must be normalized so the intersection parameter is in blocks. */
public record Ray(Vec origin, Vec unitDirection, double reach) {}

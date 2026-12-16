package perfecthitbox;

import java.util.UUID;

public record PoseKey(long worldEpoch, UUID entity, long frame, long resourceEpoch) {}

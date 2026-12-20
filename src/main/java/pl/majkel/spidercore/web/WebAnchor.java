package pl.majkel.spidercore.web;

import java.util.Objects;
import java.util.UUID;
import org.bukkit.block.BlockFace;
import pl.majkel.spidercore.physics.Vec3;

/** A fixed point on a block's collision surface in one world. */
public record WebAnchor(UUID worldId, int blockX, int blockY, int blockZ,
                        BlockFace face, Vec3 position, String blockState) {
    public WebAnchor {
        Objects.requireNonNull(worldId, "worldId");
        Objects.requireNonNull(face, "face");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(blockState, "blockState");
        if (!face.isCartesian() || !position.isFinite() || blockState.isBlank()) {
            throw new IllegalArgumentException("Invalid web anchor surface");
        }
    }

    public int chunkX() {
        return blockX >> 4;
    }

    public int chunkZ() {
        return blockZ >> 4;
    }
}

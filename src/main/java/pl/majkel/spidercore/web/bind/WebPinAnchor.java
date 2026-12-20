package pl.majkel.spidercore.web.bind;

import java.util.UUID;
import org.bukkit.block.BlockFace;
import pl.majkel.spidercore.physics.Vec3;

/** A visual connection point. A pin never moves its target. */
public record WebPinAnchor(UUID worldId, int blockX, int blockY, int blockZ,
                           BlockFace face, Vec3 position, String blockState) {
}

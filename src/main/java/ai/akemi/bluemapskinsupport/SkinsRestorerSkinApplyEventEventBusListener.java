package ai.akemi.bluemapskinsupport;

import java.util.function.Consumer;

import org.bukkit.entity.Player;

// SkinsRestorer 15.x
import net.skinsrestorer.api.event.SkinApplyEvent;

public class SkinsRestorerSkinApplyEventEventBusListener implements Consumer<SkinApplyEvent> {
	private final BlueMapSkinSupport blueMapSkinSupport;

	public SkinsRestorerSkinApplyEventEventBusListener(BlueMapSkinSupport blueMapSkinSupport) {
		this.blueMapSkinSupport = blueMapSkinSupport;
	}

	@Override
	public void accept(SkinApplyEvent skinApplyEvent) {
		Player player = skinApplyEvent.getPlayer(Player.class);
		blueMapSkinSupport.sendMessage(BlueMapSkinSupport.MessageLevel.INFO, player.getName()
				+ " changed their skin using SkinsRestorer! Calling "
				+ "writeTrueCompositedPlayerHeadForBukkitPlayerAsynchronousCallback()…");
		blueMapSkinSupport.writeTrueCompositedPlayerHeadForBukkitPlayerAsynchronousCallback(player);
	}
}

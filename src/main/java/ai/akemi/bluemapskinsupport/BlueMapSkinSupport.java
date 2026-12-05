package ai.akemi.bluemapskinsupport;

import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.apache.commons.io.IOUtils;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.JSONValue;
import org.json.simple.parser.ParseException;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

// BlueMapAPI >= 2.0.0
import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;

// SkinsRestorer >= 15.0.0
import net.skinsrestorer.api.SkinsRestorer;
import net.skinsrestorer.api.SkinsRestorerProvider;
import net.skinsrestorer.api.VersionProvider;
import net.skinsrestorer.api.event.SkinApplyEvent;
import net.skinsrestorer.api.property.SkinProperty;

// Floodgate API
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;

public class BlueMapSkinSupport extends JavaPlugin {
	public enum MessageLevel {
		INFO(""),
		WARNING("&e"),
		ERROR("&c"),
		COMMAND("");

		private final String colorCode;

		MessageLevel(String colorCode) {
			this.colorCode = colorCode;
		}
	}

	private FileConfiguration preferences;
	private FileConfiguration messages;
	private List<String> skinProviderFallbackOrder = List.of();

	private SkinsRestorer skinsRestorerAPI;
	private BlueMapAPI blueMapAPI;

	public SkinsRestorer getSkinsRestorerAPI() {
		return skinsRestorerAPI;
	}

	public BlueMapAPI getBlueMapAPI() {
		return blueMapAPI;
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!command.getName().equalsIgnoreCase("bmss")) {
			return false;
		}
		if (args.length == 0) {
			sendMessage(MessageLevel.COMMAND, "Usage: /" + label + " <subcommand>. Use /" + label + " help for help.", sender);
			return true;
		}

		return switch (args[0].toLowerCase(Locale.ROOT)) {
			case "help" -> {
				if (args.length != 1) {
					sendMessage(MessageLevel.COMMAND, "Usage: /" + label + " help", sender);
					yield true;
				}
				sendHelp(sender, label);
				yield true;
			}
			case "reload" -> {
				if (args.length != 1) {
					sendMessage(MessageLevel.COMMAND, "Usage: /" + label + " reload", sender);
					yield true;
				}
				yield reloadCommand(sender);
			}
			case "refresh" -> {
				if (args.length != 1) {
					sendMessage(MessageLevel.COMMAND, "Usage: /" + label + " refresh", sender);
					yield true;
				}
				yield refreshCommand(sender);
			}
			default -> {
				sendMessage(MessageLevel.COMMAND, "Unknown subcommand: " + args[0], sender);
				sendMessage(MessageLevel.COMMAND, "Usage: /" + label + " <subcommand>. Use /" + label + " help for help.", sender);
				yield true;
			}
		};
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		if (!command.getName().equalsIgnoreCase("bmss") || args.length != 1) {
			return List.of();
		}

		String prefix = args[0].toLowerCase(Locale.ROOT);
		List<String> completions = new ArrayList<>();
		if ("help".startsWith(prefix)) {
			completions.add("help");
		}
		if (sender.hasPermission("bluemapskinsupport.reload") && "reload".startsWith(prefix)) {
			completions.add("reload");
		}
		if (sender.hasPermission("bluemapskinsupport.refresh") && "refresh".startsWith(prefix)) {
			completions.add("refresh");
		}
		return completions;
	}

	private void sendHelp(CommandSender sender, String label) {
		sendMessage(MessageLevel.COMMAND, "&eBlueMapSkinSupport commands:", sender);
		sendMessage(MessageLevel.COMMAND, "&f/" + label + " help &7- Show this help", sender);
		if (sender.hasPermission("bluemapskinsupport.reload")) {
			sendMessage(MessageLevel.COMMAND, "&f/" + label + " reload &7- Reload configuration (requires bluemapskinsupport.reload)", sender);
		}
		if (sender.hasPermission("bluemapskinsupport.refresh")) {
			sendMessage(MessageLevel.COMMAND, "&f/" + label + " refresh &7- Fetch heads for all online players (requires bluemapskinsupport.refresh)", sender);
		}
	}

	private boolean reloadCommand(CommandSender sender) {
		if (!sender.hasPermission("bluemapskinsupport.reload")) {
			sendMessage(MessageLevel.COMMAND, getMessageResource("insufficientPermission"), sender);
			return true;
		}

		reloadConfig();
		initialiseMessages();
		initialisePreferences();
		sendMessage(MessageLevel.COMMAND, getMessageResource("configReloadSuccess"), sender);
		return true;
	}

	private boolean refreshCommand(CommandSender sender) {
		if (!sender.hasPermission("bluemapskinsupport.refresh")) {
			sendMessage(MessageLevel.COMMAND, getMessageResource("insufficientPermission"), sender);
			return true;
		}

		int playerCount = 0;
		for (Player player : getServer().getOnlinePlayers()) {
			writeTrueCompositedPlayerHeadForBukkitPlayerAsynchronousCallback(player);
			playerCount++;
		}
		sendMessage(MessageLevel.COMMAND, "Queued head refresh for " + playerCount + " online "
				+ (playerCount == 1 ? "player." : "players."), sender);
		return true;
	}

	private String getMessageResource(String key) {
		String message = messages.getString(key);
		if (message == null) {
			sendMessage(MessageLevel.ERROR, "Missing message key '" + key + "' in messages.yml.");
		}
		return message;
	}

	public void sendMessage(MessageLevel level, String message) {
		sendMessage(level, message, getServer().getConsoleSender(), false);
	}

	public void sendMessage(MessageLevel level, String message, boolean verbose) {
		sendMessage(level, message, getServer().getConsoleSender(), verbose);
	}

	public void sendMessage(MessageLevel level, String message, CommandSender sender) {
		sendMessage(level, message, sender, false);
	}

	public void sendMessage(MessageLevel level, String message, CommandSender sender, boolean verbose) {
		if (verbose && !preferences.getBoolean("verboseLogging", false)) {
			return;
		}

		String prefix = preferences.getString("prefix", "");
		String formattedMessage = prefix + level.colorCode + message + (level.colorCode.isEmpty() ? "" : "&r");
		CommandSender recipient = sender == null ? getServer().getConsoleSender() : sender;
		recipient.sendMessage(ChatColor.translateAlternateColorCodes('&', formattedMessage));
	}

	@Override
	public void onEnable() {
		// Initialise preferences and message
		initialiseMessages();
		initialisePreferences();

		sendMessage(MessageLevel.INFO, "BlueMapSkinSupport " + this.getDescription().getVersion());
		sendMessage(MessageLevel.INFO, "(c) 2021-2026 BlueMapSkinSupport contributors");
		sendMessage(MessageLevel.INFO, this.getDescription().getWebsite());

		// Get BlueMapAPI instance upon initialisation callback
		BlueMapAPI.onEnable(blueMapAPIInstance -> {
			sendMessage(MessageLevel.INFO, "Initialising BlueMap API...");
			blueMapAPI = blueMapAPIInstance;
		});

		// Get custom skin provider plugin API instance (only one can be present at a time)
		if (getServer().getPluginManager().getPlugin("SkinsRestorer") != null) {
			sendMessage(MessageLevel.INFO, "SkinsRestorer detected! Using SkinsRestorer API...");
			// SkinsRestorer 15.x
			skinsRestorerAPI = SkinsRestorerProvider.get();
			if (!VersionProvider.isCompatibleWith("15")) {
				sendMessage(MessageLevel.WARNING, "The version of SkinsRestorer that is currently installed (" + VersionProvider.getVersionInfo()
						+ ") is not fully supported! BlueMapSkinSupport may or may not work correctly on this version.");
			}
		}

		// Register custom skin provider plugin event listeners
		if (skinsRestorerAPI != null) {
			sendMessage(MessageLevel.INFO, "Registering SkinsRestorer event listeners");
			getSkinsRestorerAPI().getEventBus().subscribe(this, SkinApplyEvent.class, new SkinsRestorerSkinApplyEventEventBusListener(this));
		}

		// Register native Bukkit event listeners
		sendMessage(MessageLevel.INFO, "Registering native Bukkit event listeners");
		getServer().getPluginManager().registerEvents(new NativeBukkitEventListeners(this), this);
	}

	private void initialisePreferences() {
		preferences = getConfig();
		sendMessage(MessageLevel.INFO, "Initialising preferences", true);

		if (!getDataFolder().exists()) {
			getDataFolder().mkdirs();
		}
		if (!new File(getDataFolder(), "config.yml").exists()) {
			sendMessage(MessageLevel.INFO, "Generating default configuration", true);
			saveDefaultConfig();
		}

		// Define default preference values
		preferences.addDefault("prefix", "&b[BlueMapSkinSupport]&r ");
		preferences.addDefault("skinProviderFallbackOrder", List.of("Ely.by", "SkinsRestorer", "Geyser"));
		preferences.addDefault("verboseLogging", false);

		// Configure preference writer
		preferences.options().copyHeader(true);
		preferences.options().copyDefaults(true);
		skinProviderFallbackOrder = readSkinProviderFallbackOrder();

		// Remove deprecated preference keys
		preferences.set("webroot", null);
		preferences.set("alsoWriteToLegacyUnifiedDirectory", null);
		preferences.set("alwaysUseCustomSkinProviderPluginForSkinLookup", null);
		preferences.set("alwaysUseSkinsRestorerForSkinLookup", null);
		// Set internal preferences file format revision number
		preferences.set("prefsRevision", 5);

		// Write preferences to disk
		saveConfig();
		sendMessage(MessageLevel.INFO, "Preferences initialisation complete!", true);
	}

	private void initialiseMessages() {
		File messagesFile = new File(getDataFolder(), "messages.yml");
		if (!messagesFile.exists()) {
			saveResource("messages.yml", false);
		}
		messages = YamlConfiguration.loadConfiguration(messagesFile);
	}

	private List<String> readSkinProviderFallbackOrder() {
		List<?> configuredProviders = preferences.getList("skinProviderFallbackOrder");
		if (configuredProviders == null) {
			sendMessage(MessageLevel.WARNING, "skinProviderFallbackOrder must be a YAML list; no fallback providers will be used.");
			return List.of();
		}

		List<String> providerOrder = new ArrayList<>();
		Set<String> seenProviders = new HashSet<>();
		for (Object configuredProvider : configuredProviders) {
			if (!(configuredProvider instanceof String providerName) || providerName.isBlank()) {
				sendMessage(MessageLevel.WARNING, "Ignoring an empty or non-string entry in skinProviderFallbackOrder.");
				continue;
			}

			String provider = providerName.trim().toLowerCase(Locale.ROOT);
			if (!provider.equals("ely.by") && !provider.equals("skinsrestorer") && !provider.equals("geyser")) {
				sendMessage(MessageLevel.WARNING, "Ignoring unsupported skin provider '" + providerName
						+ "' in skinProviderFallbackOrder. Supported providers: Ely.by, SkinsRestorer, Geyser");
				continue;
			}
			if (!seenProviders.add(provider)) {
				sendMessage(MessageLevel.WARNING, "Ignoring duplicate skin provider '" + providerName + "' in skinProviderFallbackOrder.");
				continue;
			}
			providerOrder.add(provider);
		}
		return List.copyOf(providerOrder);
	}

	public boolean doesPlayerHaveCustomSkinSetViaSkinsRestorer(Player targetPlayer) {
		return getSkinsRestorerAPI().getPlayerStorage().getSkinIdOfPlayer(targetPlayer.getUniqueId()).isPresent();
	}

	public void writeTrueCompositedPlayerHeadForBukkitPlayerAsynchronousCallback(Player targetPlayer) {
		sendMessage(MessageLevel.INFO, "Notification callback received! Waiting 120 ticks (~6 seconds at 20 TPS) before actually executing...", true);
		getServer().getScheduler().runTaskLaterAsynchronously(this, () -> {
			UUID playerUUID;
			String playerUUIDString;
			try {
				playerUUID = targetPlayer.getUniqueId();
				playerUUIDString = playerUUID.toString();
			} catch (NullPointerException e) {
				sendMessage(MessageLevel.ERROR, "targetPlayer is null! This usually happens when a player joins and leaves quickly within "
						+ "120 ticks (~6 seconds at 20 TPS).");
				return;
			}

			if (getServer().getPlayer(playerUUID) == null) {
				sendMessage(MessageLevel.ERROR, "Underlying true Player for targetPlayer is null! This usually happens when a player joins and "
						+ "leaves quickly within 120 ticks (~6 seconds at 20 TPS).");
				return;
			}

			sendMessage(MessageLevel.INFO, "Attempting to derive " + targetPlayer.getName() + "'s skin using Mojang first.", true);
			sendMessage(MessageLevel.INFO, "Using " + targetPlayer.getName() + "'s native Mojang UUID to derive their true skin.", true);
			String effectiveDerivedUUID = deriveMojangUUIDFromMojangUsername(targetPlayer.getName());
			String skinTextureURL = null;
			if (effectiveDerivedUUID != null) {
				sendMessage(MessageLevel.INFO, "Native Mojang UUID for " + targetPlayer.getName() + " is " + effectiveDerivedUUID + "!", true);
				sendMessage(MessageLevel.INFO, "Processing true composited 8x8@1x head+head2 image for " + targetPlayer.getName()
						+ " with player UUID " + playerUUIDString + " using effective derived Mojang UUID "
						+ effectiveDerivedUUID + "...", true);
				skinTextureURL = deriveSkinTextureURLStringFromMojangUUID(effectiveDerivedUUID);
			}
			if (skinTextureURL == null) {
				sendMessage(MessageLevel.INFO, "Mojang did not provide a skin for " + targetPlayer.getName()
						+ "; trying configured fallback providers in order: "
						+ String.join(", ", skinProviderFallbackOrder), true);
				skinTextureURL = deriveSkinTextureURLStringFromCustomProviders(targetPlayer, playerUUID);
			}
			if (skinTextureURL == null) {
				sendMessage(MessageLevel.WARNING, "No Mojang or fallback provider skin could be found for " + targetPlayer.getName());
				return;
			}
			BufferedImage headImage =
				compositeUnifiedPlayerHeadTextureViaHeadAndHead2ForSkinTextureURLString(skinTextureURL);
			if (headImage != null) {
				writeFinalCompositedHeadImageToDiskForPlayerUUID(headImage, playerUUIDString);
			}
		}, 120);
	}

	private String deriveSkinTextureURLStringFromCustomProviders(Player targetPlayer, UUID playerUUID) {
		for (String provider : skinProviderFallbackOrder) {
			String skinTextureURL = switch (provider) {
				case "ely.by" -> deriveSkinTextureURLStringFromElyByUsername(targetPlayer.getName());
				case "skinsrestorer" -> deriveSkinTextureURLStringFromSkinsRestorer(targetPlayer, playerUUID);
				case "geyser" -> deriveSkinTextureURLStringFromGeyser(targetPlayer, playerUUID);
				default -> null;
			};
			if (skinTextureURL != null) {
				sendMessage(MessageLevel.INFO, "Using the " + provider + " skin for " + targetPlayer.getName() + ".", true);
				return skinTextureURL;
			}
		}
		return null;
	}

	private String deriveSkinTextureURLStringFromGeyser(Player targetPlayer, UUID playerUUID) {
		JSONObject linkedAccount = requestGeyserAPIObject("/v2/link/java/" + playerUUID, "linked Bedrock account");
		if (linkedAccount != null) {
			Object bedrockId = linkedAccount.get("bedrock_id");
			if (bedrockId == null || !bedrockId.toString().matches("\\d+")) {
				sendMessage(MessageLevel.WARNING, "Geyser returned an invalid linked Bedrock XUID for UUID " + playerUUID + ".");
			} else {
				String linkedSkin = deriveSkinTextureURLStringFromGeyserXuid(bedrockId.toString());
				if (linkedSkin != null) {
					sendMessage(MessageLevel.INFO, "Using the Geyser Global Linking skin for " + targetPlayer.getName() + ".", true);
					return linkedSkin;
				}
			}
		} else {
			sendMessage(MessageLevel.INFO, "Geyser Global Linking has no linked Bedrock account for UUID " + playerUUID + ".", true);
		}

		return deriveSkinTextureURLStringFromFloodgate(targetPlayer, playerUUID);
	}

	private String deriveSkinTextureURLStringFromFloodgate(Player targetPlayer, UUID playerUUID) {
		if (getServer().getPluginManager().getPlugin("floodgate") == null) {
			return null;
		}

		FloodgateApi floodgateAPI = FloodgateApi.getInstance();
		if (floodgateAPI == null) {
			sendMessage(MessageLevel.WARNING, "Floodgate is installed but its API is unavailable.");
			return null;
		}
		FloodgatePlayer floodgatePlayer = floodgateAPI.getPlayer(playerUUID);
		if (floodgatePlayer == null) {
			sendMessage(MessageLevel.INFO, targetPlayer.getName() + " is not a Floodgate player.", true);
			return null;
		}

		String xuid = floodgatePlayer.getXuid();
		if (xuid == null || !xuid.matches("\\d+")) {
			sendMessage(MessageLevel.WARNING, "Floodgate returned an invalid XUID for " + targetPlayer.getName() + ".");
			return null;
		}

		String skinTextureURL = deriveSkinTextureURLStringFromGeyserXuid(xuid);
		if (skinTextureURL != null) {
			sendMessage(MessageLevel.INFO, "Using the Geyser skin from Floodgate for " + targetPlayer.getName() + ".", true);
		}
		return skinTextureURL;
	}

	private String deriveSkinTextureURLStringFromGeyserXuid(String xuid) {
		JSONObject skin = requestGeyserAPIObject("/v2/skin/" + xuid, "Bedrock skin");
		if (skin == null) {
			sendMessage(MessageLevel.INFO, "Geyser has no converted skin stored for Bedrock XUID " + xuid + ".", true);
			return null;
		}

		Object value = skin.get("value");
		if (!(value instanceof String texturesBase64)) {
			sendMessage(MessageLevel.INFO, "Geyser returned no converted skin data for Bedrock XUID " + xuid + ".", true);
			return null;
		}
		return deriveSkinTextureURLStringFromBase64Blob(texturesBase64);
	}

	private JSONObject requestGeyserAPIObject(String endpoint, String responseDescription) {
		HttpURLConnection connection = null;
		try {
			connection = (HttpURLConnection) URI.create("https://api.geysermc.org" + endpoint).toURL().openConnection();
			connection.setConnectTimeout(10000);
			connection.setReadTimeout(10000);
			connection.setRequestProperty("Accept", "application/json");

			int responseCode = connection.getResponseCode();
			if (responseCode == HttpURLConnection.HTTP_NO_CONTENT || responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
				return null;
			}
			if (responseCode != HttpURLConnection.HTTP_OK) {
				sendMessage(MessageLevel.WARNING, "Geyser " + responseDescription + " lookup returned HTTP status " + responseCode + ".");
				return null;
			}

			String responseBody;
			try (InputStream response = connection.getInputStream()) {
				responseBody = IOUtils.toString(response, StandardCharsets.UTF_8);
			}
			if (responseBody.isBlank()) {
				return null;
			}
			Object parsedResponse = JSONValue.parseWithException(responseBody);
			if (!(parsedResponse instanceof JSONObject responseObject)) {
				sendMessage(MessageLevel.WARNING, "Geyser returned an invalid " + responseDescription + " response.");
				return null;
			}
			return responseObject.isEmpty() ? null : responseObject;
		} catch (ParseException e) {
			sendMessage(MessageLevel.WARNING, "Geyser returned invalid " + responseDescription + " data.");
		} catch (IOException | IllegalArgumentException e) {
			sendMessage(MessageLevel.WARNING, "An error occurred while requesting " + responseDescription + " from Geyser.");
		} finally {
			if (connection != null) {
				connection.disconnect();
			}
		}
		return null;
	}

	private String deriveSkinTextureURLStringFromSkinsRestorer(Player targetPlayer, UUID playerUUID) {
		if (getSkinsRestorerAPI() == null) {
			return null;
		}
		try {
			if (!doesPlayerHaveCustomSkinSetViaSkinsRestorer(targetPlayer)) {
				return null;
			}
			Optional<SkinProperty> skinsRestorerSkin = getSkinsRestorerAPI().getPlayerStorage()
				.getSkinForPlayer(playerUUID, targetPlayer.getName());
			if (skinsRestorerSkin.isEmpty()) {
				sendMessage(MessageLevel.WARNING, "SkinsRestorer did not return skin data for " + targetPlayer.getName() + ".");
				return null;
			}
			return deriveSkinTextureURLStringFromBase64Blob(skinsRestorerSkin.get().getValue());
		} catch (Exception e) {
			sendMessage(MessageLevel.WARNING, "SkinsRestorer skin lookup failed for " + targetPlayer.getName() + ".");
			return null;
		}
	}

	private String deriveSkinTextureURLStringFromElyByUsername(String username) {
		HttpURLConnection connection = null;
		try {
			connection = (HttpURLConnection) URI.create(
				"https://skinsystem.ely.by/profile/" + username + "?unsigned=false"
			).toURL().openConnection();
			connection.setConnectTimeout(10000);
			connection.setReadTimeout(10000);
			int responseCode = connection.getResponseCode();
			if (responseCode == HttpURLConnection.HTTP_NO_CONTENT || responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
				sendMessage(MessageLevel.INFO, "Ely.by has no skin for " + username + ".", true);
				return null;
			}
			if (responseCode != HttpURLConnection.HTTP_OK) {
				sendMessage(MessageLevel.WARNING, "Ely.by skin lookup for " + username + " returned HTTP status " + responseCode + ".");
				return null;
			}

			String responseBody;
			try (InputStream response = connection.getInputStream()) {
				responseBody = IOUtils.toString(response, StandardCharsets.UTF_8);
			}
			Object parsedResponse = JSONValue.parseWithException(responseBody);
			if (!(parsedResponse instanceof JSONObject profile)) {
				sendMessage(MessageLevel.WARNING, "Ely.by returned an invalid skin profile for " + username + ".");
				return null;
			}
			Object propertiesValue = profile.get("properties");
			if (!(propertiesValue instanceof JSONArray properties)) {
				return null;
			}
			for (Object propertyValue : properties) {
				if (!(propertyValue instanceof JSONObject property) || !"textures".equals(property.get("name"))) {
					continue;
				}
				Object value = property.get("value");
				if (value instanceof String texturesBase64) {
					return deriveSkinTextureURLStringFromBase64Blob(texturesBase64);
				}
			}
			sendMessage(MessageLevel.INFO, "Ely.by returned no skin texture for " + username + ".", true);
		} catch (ParseException e) {
			sendMessage(MessageLevel.WARNING, "Ely.by returned invalid skin data for " + username + ".");
		} catch (IOException | IllegalArgumentException e) {
			sendMessage(MessageLevel.WARNING, "An error occurred while requesting " + username + "'s skin from Ely.by.");
		} finally {
			if (connection != null) {
				connection.disconnect();
			}
		}
		return null;
	}

	public String getCurrentBukkitServerRootDirectoryWithoutTrailingSlash() {
		return new File("").getAbsolutePath();
	}

	public String getCurrentBukkitServerRootDirectoryWithTrailingSlash() {
		return getCurrentBukkitServerRootDirectoryWithoutTrailingSlash() + "/";
	}

	public String deriveSkinTextureURLStringFromBase64Blob(String base64Blob) {
		try {
			String skinJSONString = new String(Base64.getDecoder().decode(base64Blob), StandardCharsets.UTF_8);
			Object parsedSkinJSON = JSONValue.parseWithException(skinJSONString);
			if (!(parsedSkinJSON instanceof JSONObject skinJSONRoot)) {
				sendMessage(MessageLevel.WARNING, "A skin provider returned invalid texture data.");
				return null;
			}
			Object texturesValue = skinJSONRoot.get("textures");
			if (!(texturesValue instanceof JSONObject skinJSONTexturesDict)) {
				sendMessage(MessageLevel.INFO, "A skin provider returned no skin texture.", true);
				return null;
			}
			Object skinValue = skinJSONTexturesDict.get("SKIN");
			if (!(skinValue instanceof JSONObject skinJSONSkinElement)
				|| !(skinJSONSkinElement.get("url") instanceof String skinTextureURL)) {
				sendMessage(MessageLevel.INFO, "A skin provider returned no skin texture.", true);
				return null;
			}
			return skinTextureURL;
		} catch (ParseException e) {
			sendMessage(MessageLevel.WARNING, "Skin provider returned invalid texture data.");
		} catch (IllegalArgumentException e) {
			sendMessage(MessageLevel.WARNING, "A skin provider returned invalid base64 texture data.");
		}
		return null;
	}

	public String deriveMojangUUIDFromMojangUsername(String mojangUsername) {
		try {
			sendMessage(MessageLevel.INFO, "Deriving Mojang UUID for the username " + mojangUsername + "...", true);
			String userProfileAPIResponse;
			try (InputStream response = URI.create(
				"https://api.mojang.com/users/profiles/minecraft/" + mojangUsername
			).toURL().openStream()) {
				userProfileAPIResponse = IOUtils.toString(response, StandardCharsets.UTF_8);
			}
			if (userProfileAPIResponse.isBlank()) {
				sendMessage(MessageLevel.INFO, "Mojang has no profile for username " + mojangUsername + ".", true);
				return null;
			}
			JSONObject userProfileJSON = (JSONObject) JSONValue.parseWithException(userProfileAPIResponse);
			Object id = userProfileJSON == null ? null : userProfileJSON.get("id");
			if (id == null) {
				sendMessage(MessageLevel.INFO, "Mojang returned no UUID for username " + mojangUsername + ".", true);
				return null;
			}
			String derivedMojangUUID = id.toString();
			sendMessage(MessageLevel.INFO, "Mojang UUID for Mojang username " + mojangUsername + " is " + derivedMojangUUID + "!", true);
			return derivedMojangUUID;
		} catch (ParseException e) {
			sendMessage(MessageLevel.WARNING, "Mojang UUID lookup returned an invalid response for " + mojangUsername + ".");
		} catch (MalformedURLException e) {
			sendMessage(MessageLevel.WARNING, "Could not build Mojang UUID lookup URL for " + mojangUsername + ".");
		} catch (IOException e) {
			sendMessage(MessageLevel.WARNING, "Mojang UUID lookup failed for " + mojangUsername + " (network/API error).");
		}
		return null;
	}

	public String deriveSkinTextureURLStringFromMojangUUID(String mojangUUID) {
		try {
			sendMessage(MessageLevel.INFO, "Deriving skinTextureURL for Mojang UUID " + mojangUUID + " via Mojang session API response...", true);
			String mojangSessionAPIResponse;
			try (InputStream response = URI.create(
				"https://sessionserver.mojang.com/session/minecraft/profile/" + mojangUUID
			).toURL().openStream()) {
				mojangSessionAPIResponse = IOUtils.toString(response, StandardCharsets.UTF_8);
			}
			Object parsedResponse = JSONValue.parseWithException(mojangSessionAPIResponse);
			if (!(parsedResponse instanceof JSONObject mojangJSONRoot)
				|| !(mojangJSONRoot.get("properties") instanceof JSONArray properties)) {
				sendMessage(MessageLevel.INFO, "Mojang returned no skin properties for UUID " + mojangUUID + ".", true);
				return null;
			}
			for (Object propertyValue : properties) {
				if (!(propertyValue instanceof JSONObject property)
					|| !"textures".equals(property.get("name"))
					|| !(property.get("value") instanceof String texturesBase64)) {
					continue;
				}
				sendMessage(MessageLevel.INFO, "mojangSkinBase64Blob for Mojang UUID " + mojangUUID + " is " + texturesBase64, true);
				String skinTextureURL = deriveSkinTextureURLStringFromBase64Blob(texturesBase64);
				sendMessage(MessageLevel.INFO, "Derived skin texture URL for Mojang UUID " + mojangUUID + " is " + skinTextureURL + "!", true);
				return skinTextureURL;
			}
			sendMessage(MessageLevel.INFO, "Mojang returned no textures property for UUID " + mojangUUID + ".", true);
		} catch (ParseException e) {
			sendMessage(MessageLevel.WARNING, "Mojang session lookup returned an invalid response for UUID " + mojangUUID + ".");
		} catch (IOException e) {
			sendMessage(MessageLevel.WARNING, "Mojang session lookup failed for UUID " + mojangUUID + " (network/API error).");
		}
		return null;
	}

	public BufferedImage compositeUnifiedPlayerHeadTextureViaHeadAndHead2ForSkinTextureURLString(String skinTextureURL) {
		// BlueMap generates 8x8@1x player head images that composite the head and head2 together.
		// The stock functionality is replicated 100% exactly here. (Including saving to a 32-bit PNG!)
		try {
			sendMessage(MessageLevel.INFO, "Processing raw skin for " + skinTextureURL + "...", true);
			BufferedImage rawSkin = ImageIO.read(URI.create(skinTextureURL).toURL());
			sendMessage(MessageLevel.INFO, "Extracting head1 texture from " + skinTextureURL + "...", true);
			BufferedImage head1 = rawSkin.getSubimage(8, 8, 8, 8);
			sendMessage(MessageLevel.INFO, "Extracting head2 texture from " + skinTextureURL + "...", true);
			BufferedImage head2 = rawSkin.getSubimage(40, 8, 8, 8);
			sendMessage(MessageLevel.INFO, "Compositing head1+head2 textures into an unified head texture for " + skinTextureURL + "...", true);
			BufferedImage composite = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
			Graphics compositeGraphics = composite.getGraphics();
			compositeGraphics.drawImage(head1, 0, 0, null);
			compositeGraphics.drawImage(head2, 0, 0, null);
			sendMessage(MessageLevel.INFO, "Composition of head1+head2 textures completed for " + skinTextureURL + "!", true);
			return composite;
		} catch (IOException e) {
			sendMessage(MessageLevel.ERROR, "A network error occurred while attempting to read the Minecraft skin texture located at " + skinTextureURL + "!");
		}
		return null;
	}

	public void writeFinalCompositedHeadImageToDiskForPlayerUUID(BufferedImage headImage, String playerUUIDString) {
		// BlueMap >= 3.8 (BlueMapAPI >= 2.3.0) stores player heads per map rather than in a shared directory.
		for (BlueMapMap iteratedMap : getBlueMapAPI().getMaps()) {
			sendMessage(MessageLevel.INFO, "Writing final composited 8x8@1x head+head2 image for player UUID " + playerUUIDString
					+ " to asset storage directory for map ID " + iteratedMap.getId() + "...", true);
			try (OutputStream finalCompositedHeadImage = iteratedMap.getAssetStorage()
				.writeAsset("playerheads/" + playerUUIDString + ".png")) {
				ImageIO.write(headImage, "png", finalCompositedHeadImage);
			} catch (IOException e) {
				sendMessage(MessageLevel.ERROR, "An I/O error occurred while attempting to write the composited 8x8@1x head+head2 image for "
						+ "player UUID " + playerUUIDString + "!");
				sendMessage(MessageLevel.ERROR, "Please make sure that your filesystem permissions are set correctly!");
			}
		}
	}
}

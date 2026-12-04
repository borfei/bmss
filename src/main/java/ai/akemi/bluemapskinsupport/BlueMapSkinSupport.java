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
			sendCommandMessage(sender, "Usage: /" + label + " <subcommand>. Use /" + label + " help for help.");
			return true;
		}

		return switch (args[0].toLowerCase(Locale.ROOT)) {
			case "help" -> {
				if (args.length != 1) {
					sendCommandMessage(sender, "Usage: /" + label + " help");
					yield true;
				}
				sendHelp(sender, label);
				yield true;
			}
			case "reload" -> {
				if (args.length != 1) {
					sendCommandMessage(sender, "Usage: /" + label + " reload");
					yield true;
				}
				yield reloadCommand(sender);
			}
			default -> {
				sendCommandMessage(sender, "Unknown subcommand: " + args[0]);
				sendCommandMessage(sender, "Usage: /" + label + " <subcommand>. Use /" + label + " help for help.");
				yield true;
			}
		};
	}

	private void sendHelp(CommandSender sender, String label) {
		sendCommandMessage(sender, "&eBlueMapSkinSupport commands:");
		sendCommandMessage(sender, "&f/" + label + " help &7- Show this help");
		sendCommandMessage(sender, "&f/" + label + " reload &7- Reload configuration (requires bluemapskinsupport.reload)");
	}

	private boolean reloadCommand(CommandSender sender) {
		if (!sender.hasPermission("bluemapskinsupport.reload")) {
			sendCommandMessage(sender, "&cYou do not have permission to use this command.");
			return true;
		}

		reloadConfig();
		initialiseMessages();
		initialisePreferences();
		sendCommandMessage(sender, getMessage("config-reload-success"));
		return true;
	}

	private String getMessage(String key) {
		String message = messages.getString(key);
		if (message == null) {
			sendErrorMessage("Missing message key '" + key + "' in messages.yml.");
		}
		return message;
	}

	private void sendCommandMessage(CommandSender sender, String message) {
		String prefix = preferences.getString("prefix", "");
		sender.sendMessage(ChatColor.translateAlternateColorCodes('&', prefix + message));
	}

	public void sendInfoMessage(String message) {
		sendCommandMessage(getServer().getConsoleSender(), message);
	}

	public void sendWarningMessage(String message) {
		sendCommandMessage(getServer().getConsoleSender(), "&e" + message + "&r");
	}

	public void sendErrorMessage(String message) {
		sendCommandMessage(getServer().getConsoleSender(), "&c" + message + "&r");
	}

	@Override
	public void onEnable() {
		// Initialise preferences and message
		initialiseMessages();
		initialisePreferences();

		sendInfoMessage("BlueMapSkinSupport " + this.getDescription().getVersion());
		sendInfoMessage("(c) 2021-2026 BlueMapSkinSupport contributors");
		sendInfoMessage(this.getDescription().getWebsite());

		// Get BlueMapAPI instance upon initialisation callback
		BlueMapAPI.onEnable(blueMapAPIInstance -> {
			sendInfoMessage("Initialising BlueMap API...");
			blueMapAPI = blueMapAPIInstance;
		});

		// Get custom skin provider plugin API instance (only one can be present at a time)
		if (getServer().getPluginManager().getPlugin("SkinsRestorer") != null) {
			sendInfoMessage("SkinsRestorer detected! Using SkinsRestorer API...");
			// SkinsRestorer 15.x
			skinsRestorerAPI = SkinsRestorerProvider.get();
			if (!VersionProvider.isCompatibleWith("15")) {
				sendWarningMessage(
					"The version of SkinsRestorer that is currently installed (" + VersionProvider.getVersionInfo()
						+ ") is not fully supported! BlueMapSkinSupport may or may not work correctly on this version."
				);
			}
		}

		// Register custom skin provider plugin event listeners
		if (skinsRestorerAPI != null) {
			sendInfoMessage("Registering SkinsRestorer event listeners");
			getSkinsRestorerAPI().getEventBus().subscribe(this, SkinApplyEvent.class, new SkinsRestorerSkinApplyEventEventBusListener(this));
		}

		// Register native Bukkit event listeners
		sendInfoMessage("Registering native Bukkit event listeners");
		getServer().getPluginManager().registerEvents(new NativeBukkitEventListeners(this), this);
	}

	private void initialisePreferences() {
		preferences = getConfig();
		logInfo("Initialising preferences...");

		if (!getDataFolder().exists()) {
			logInfo("Creating preferences data folder...");
			getDataFolder().mkdirs();
		}

		if (!new File(getDataFolder(), "config.yml").exists()) {
			logInfo("Writing a fresh copy of config.yml...");
			saveDefaultConfig();
		}

		// Define default preference values
		preferences.addDefault("prefix", "&8[&bBMSS&8] &r");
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
		preferences.set("prefsRevision", 4);

		// Write preferences to disk
		saveConfig();
		logInfo("Preferences initialisation complete!");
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
			sendWarningMessage("skinProviderFallbackOrder must be a YAML list; no fallback providers will be used.");
			return List.of();
		}

		List<String> providerOrder = new ArrayList<>();
		Set<String> seenProviders = new HashSet<>();
		for (Object configuredProvider : configuredProviders) {
			if (!(configuredProvider instanceof String providerName) || providerName.isBlank()) {
				sendWarningMessage("Ignoring an empty or non-string entry in skinProviderFallbackOrder.");
				continue;
			}

			String provider = providerName.trim().toLowerCase(Locale.ROOT);
			if (!provider.equals("ely.by") && !provider.equals("skinsrestorer") && !provider.equals("geyser")) {
				sendWarningMessage(
					"Ignoring unsupported skin provider '" + providerName
						+ "' in skinProviderFallbackOrder. Supported providers: Ely.by, SkinsRestorer, Geyser"
				);
				continue;
			}
			if (!seenProviders.add(provider)) {
				sendWarningMessage("Ignoring duplicate skin provider '" + providerName + "' in skinProviderFallbackOrder.");
				continue;
			}
			providerOrder.add(provider);
		}
		return List.copyOf(providerOrder);
	}

	public void logInfo(String logString) {
		if (preferences.getBoolean("verboseLogging")) {
			sendInfoMessage(logString);
		}
	}

	public void logWarning(String logString) {
		if (preferences.getBoolean("verboseLogging")) {
			sendWarningMessage(logString);
		}
	}
	
	public void logError(String logString) {
		if (preferences.getBoolean("verboseLogging")) {
			sendErrorMessage(logString);
		}
	}

	public boolean doesPlayerHaveCustomSkinSetViaSkinsRestorer(Player targetPlayer) {
		return getSkinsRestorerAPI().getPlayerStorage().getSkinIdOfPlayer(targetPlayer.getUniqueId()).isPresent();
	}

	public void writeTrueCompositedPlayerHeadForBukkitPlayerAsynchronousCallback(Player targetPlayer) {
		logInfo("Notification callback received! Waiting 120 ticks (~6 seconds at 20 TPS) before actually executing...");
		getServer().getScheduler().runTaskLaterAsynchronously(this, () -> {
			UUID playerUUID;
			String playerUUIDString;
			try {
				playerUUID = targetPlayer.getUniqueId();
				playerUUIDString = playerUUID.toString();
			} catch (NullPointerException e) {
				sendErrorMessage(
					"targetPlayer is null! This usually happens when a player joins and leaves quickly within "
						+ "120 ticks (~6 seconds at 20 TPS)."
				);
				return;
			}

			if (getServer().getPlayer(playerUUID) == null) {
				sendErrorMessage(
					"Underlying true Player for targetPlayer is null! This usually happens when a player joins and "
						+ "leaves quickly within 120 ticks (~6 seconds at 20 TPS)."
				);
				return;
			}

			logInfo("Attempting to derive " + targetPlayer.getName() + "'s skin using Mojang first.");
			logInfo("Using " + targetPlayer.getName() + "'s native Mojang UUID to derive their true skin.");
			String effectiveDerivedUUID = deriveMojangUUIDFromMojangUsername(targetPlayer.getName());
			String skinTextureURL = null;
			if (effectiveDerivedUUID != null) {
				logInfo("Native Mojang UUID for " + targetPlayer.getName() + " is " + effectiveDerivedUUID + "!");
				logInfo(
					"Processing true composited 8x8@1x head+head2 image for " + targetPlayer.getName()
						+ " with player UUID " + playerUUIDString + " using effective derived Mojang UUID "
						+ effectiveDerivedUUID + "..."
				);
				skinTextureURL = deriveSkinTextureURLStringFromMojangUUID(effectiveDerivedUUID);
			}
			if (skinTextureURL == null) {
				logInfo(
					"Mojang did not provide a skin for " + targetPlayer.getName()
						+ "; trying configured fallback providers in order: "
						+ String.join(", ", skinProviderFallbackOrder)
				);
				skinTextureURL = deriveSkinTextureURLStringFromCustomProviders(targetPlayer, playerUUID);
			}
			if (skinTextureURL == null) {
				sendWarningMessage("No Mojang or fallback provider skin could be found for " + targetPlayer.getName());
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
				logInfo("Using the " + provider + " skin for " + targetPlayer.getName() + ".");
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
				sendWarningMessage("Geyser returned an invalid linked Bedrock XUID for UUID " + playerUUID + ".");
			} else {
				String linkedSkin = deriveSkinTextureURLStringFromGeyserXuid(bedrockId.toString());
				if (linkedSkin != null) {
					logInfo("Using the Geyser Global Linking skin for " + targetPlayer.getName() + ".");
					return linkedSkin;
				}
			}
		} else {
			logInfo("Geyser Global Linking has no linked Bedrock account for UUID " + playerUUID + ".");
		}

		return deriveSkinTextureURLStringFromFloodgate(targetPlayer, playerUUID);
	}

	private String deriveSkinTextureURLStringFromFloodgate(Player targetPlayer, UUID playerUUID) {
		if (getServer().getPluginManager().getPlugin("floodgate") == null) {
			return null;
		}

		FloodgateApi floodgateAPI = FloodgateApi.getInstance();
		if (floodgateAPI == null) {
			sendWarningMessage("Floodgate is installed but its API is unavailable.");
			return null;
		}
		FloodgatePlayer floodgatePlayer = floodgateAPI.getPlayer(playerUUID);
		if (floodgatePlayer == null) {
			logInfo(targetPlayer.getName() + " is not a Floodgate player.");
			return null;
		}

		String xuid = floodgatePlayer.getXuid();
		if (xuid == null || !xuid.matches("\\d+")) {
			sendWarningMessage("Floodgate returned an invalid XUID for " + targetPlayer.getName() + ".");
			return null;
		}

		String skinTextureURL = deriveSkinTextureURLStringFromGeyserXuid(xuid);
		if (skinTextureURL != null) {
			logInfo("Using the Geyser skin from Floodgate for " + targetPlayer.getName() + ".");
		}
		return skinTextureURL;
	}

	private String deriveSkinTextureURLStringFromGeyserXuid(String xuid) {
		JSONObject skin = requestGeyserAPIObject("/v2/skin/" + xuid, "Bedrock skin");
		if (skin == null) {
			logInfo("Geyser has no converted skin stored for Bedrock XUID " + xuid + ".");
			return null;
		}

		Object value = skin.get("value");
		if (!(value instanceof String texturesBase64)) {
			logInfo("Geyser returned no converted skin data for Bedrock XUID " + xuid + ".");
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
				sendWarningMessage("Geyser " + responseDescription + " lookup returned HTTP status " + responseCode + ".");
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
				sendWarningMessage("Geyser returned an invalid " + responseDescription + " response.");
				return null;
			}
			return responseObject.isEmpty() ? null : responseObject;
		} catch (ParseException e) {
			sendWarningMessage("Geyser returned invalid " + responseDescription + " data.");
		} catch (IOException | IllegalArgumentException e) {
			sendWarningMessage("An error occurred while requesting " + responseDescription + " from Geyser.");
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
				sendWarningMessage("SkinsRestorer did not return skin data for " + targetPlayer.getName() + ".");
				return null;
			}
			return deriveSkinTextureURLStringFromBase64Blob(skinsRestorerSkin.get().getValue());
		} catch (Exception e) {
			sendWarningMessage(
				"An error occurred while attempting to acquire the SkinsRestorer skin data for "
					+ targetPlayer.getName() + "'s fallback skin."
			);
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
				logInfo("Ely.by has no skin for " + username + ".");
				return null;
			}
			if (responseCode != HttpURLConnection.HTTP_OK) {
				sendWarningMessage("Ely.by skin lookup for " + username + " returned HTTP status " + responseCode + ".");
				return null;
			}

			String responseBody;
			try (InputStream response = connection.getInputStream()) {
				responseBody = IOUtils.toString(response, StandardCharsets.UTF_8);
			}
			Object parsedResponse = JSONValue.parseWithException(responseBody);
			if (!(parsedResponse instanceof JSONObject profile)) {
				sendWarningMessage("Ely.by returned an invalid skin profile for " + username + ".");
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
			logInfo("Ely.by returned no skin texture for " + username + ".");
		} catch (ParseException e) {
			sendWarningMessage("Ely.by returned invalid skin data for " + username + ".");
		} catch (IOException | IllegalArgumentException e) {
			sendWarningMessage("An error occurred while requesting " + username + "'s skin from Ely.by.");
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
				sendWarningMessage("A skin provider returned invalid texture data.");
				return null;
			}
			Object texturesValue = skinJSONRoot.get("textures");
			if (!(texturesValue instanceof JSONObject skinJSONTexturesDict)) {
				logInfo("A skin provider returned no skin texture.");
				return null;
			}
			Object skinValue = skinJSONTexturesDict.get("SKIN");
			if (!(skinValue instanceof JSONObject skinJSONSkinElement)
				|| !(skinJSONSkinElement.get("url") instanceof String skinTextureURL)) {
				logInfo("A skin provider returned no skin texture.");
				return null;
			}
			return skinTextureURL;
		} catch (ParseException e) {
			sendWarningMessage(
				"A JSON parser error occurred while attempting to parse the skin's JSON data in order to derive "
					+ "the skinTextureURL. This usually happens when the player does not have a native Mojang skin set at all."
			);
		} catch (IllegalArgumentException e) {
			sendWarningMessage("A skin provider returned invalid base64 texture data.");
		}
		return null;
	}

	public String deriveMojangUUIDFromMojangUsername(String mojangUsername) {
		try {
			logInfo("Deriving Mojang UUID for the username " + mojangUsername + "...");
			String userProfileAPIResponse;
			try (InputStream response = URI.create(
				"https://api.mojang.com/users/profiles/minecraft/" + mojangUsername
			).toURL().openStream()) {
				userProfileAPIResponse = IOUtils.toString(response, StandardCharsets.UTF_8);
			}
			if (userProfileAPIResponse.isBlank()) {
				logInfo("Mojang has no profile for username " + mojangUsername + ".");
				return null;
			}
			JSONObject userProfileJSON = (JSONObject) JSONValue.parseWithException(userProfileAPIResponse);
			Object id = userProfileJSON == null ? null : userProfileJSON.get("id");
			if (id == null) {
				logInfo("Mojang returned no UUID for username " + mojangUsername + ".");
				return null;
			}
			String derivedMojangUUID = id.toString();
			logInfo("Mojang UUID for Mojang username " + mojangUsername + " is " + derivedMojangUUID + "!");
			return derivedMojangUUID;
		} catch (ParseException e) {
			sendWarningMessage(
				"An JSON parser error occurred while attempting to parse the Mojang user profile API response for "
					+ mojangUsername
					+ "! This usually happens when the specified username is not a valid Mojang username, or the Mojang API is inaccessible or down."
			);
		} catch (MalformedURLException e) {
			sendWarningMessage(
				"An invalid API request URL was somehow derived for " + mojangUsername
					+ "'s user profile! This should never happen."
			);
		} catch (IOException e) {
			sendWarningMessage(
				"A network error occurred while attempting to receive a response from the Mojang user profile API "
					+ "in order to derive the Mojang UUID for the username " + mojangUsername
					+ "! This usually happens when the specified username is not a valid Mojang username, or the Mojang API is inaccessible or down."
			);
		}
		return null;
	}

	public String deriveSkinTextureURLStringFromMojangUUID(String mojangUUID) {
		try {
			logInfo("Deriving skinTextureURL for Mojang UUID " + mojangUUID + " via Mojang session API response...");
			String mojangSessionAPIResponse;
			try (InputStream response = URI.create(
				"https://sessionserver.mojang.com/session/minecraft/profile/" + mojangUUID
			).toURL().openStream()) {
				mojangSessionAPIResponse = IOUtils.toString(response, StandardCharsets.UTF_8);
			}
			Object parsedResponse = JSONValue.parseWithException(mojangSessionAPIResponse);
			if (!(parsedResponse instanceof JSONObject mojangJSONRoot)
				|| !(mojangJSONRoot.get("properties") instanceof JSONArray properties)) {
				logInfo("Mojang returned no skin properties for UUID " + mojangUUID + ".");
				return null;
			}
			for (Object propertyValue : properties) {
				if (!(propertyValue instanceof JSONObject property)
					|| !"textures".equals(property.get("name"))
					|| !(property.get("value") instanceof String texturesBase64)) {
					continue;
				}
				logInfo("mojangSkinBase64Blob for Mojang UUID " + mojangUUID + " is " + texturesBase64);
				String skinTextureURL = deriveSkinTextureURLStringFromBase64Blob(texturesBase64);
				logInfo("Derived skin texture URL for Mojang UUID " + mojangUUID + " is " + skinTextureURL + "!");
				return skinTextureURL;
			}
			logInfo("Mojang returned no textures property for UUID " + mojangUUID + ".");
		} catch (ParseException e) {
			sendWarningMessage(
				"A JSON parser error occurred while attempting to parse the Mojang session API response for the "
					+ "Mojang UUID " + mojangUUID + " in order to derive the skinTextureURL!"
			);
		} catch (IOException e) {
			sendWarningMessage(
				"A network error occurred while attempting to receive a response from the Mojang session API for "
					+ "the Mojang UUID " + mojangUUID + "!"
			);
		}
		return null;
	}

	public BufferedImage compositeUnifiedPlayerHeadTextureViaHeadAndHead2ForSkinTextureURLString(String skinTextureURL) {
		// BlueMap generates 8x8@1x player head images that composite the head and head2 together.
		// The stock functionality is replicated 100% exactly here. (Including saving to a 32-bit PNG!)
		try {
			logInfo("Processing raw skin for " + skinTextureURL + "...");
			BufferedImage rawSkin = ImageIO.read(URI.create(skinTextureURL).toURL());
			logInfo("Extracting head1 texture from " + skinTextureURL + "...");
			BufferedImage head1 = rawSkin.getSubimage(8, 8, 8, 8);
			logInfo("Extracting head2 texture from " + skinTextureURL + "...");
			BufferedImage head2 = rawSkin.getSubimage(40, 8, 8, 8);
			logInfo(
				"Compositing head1+head2 textures into an unified head texture for " + skinTextureURL + "..."
			);
			BufferedImage composite = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
			Graphics compositeGraphics = composite.getGraphics();
			compositeGraphics.drawImage(head1, 0, 0, null);
			compositeGraphics.drawImage(head2, 0, 0, null);
			logInfo("Composition of head1+head2 textures completed for " + skinTextureURL + "!");
			return composite;
		} catch (IOException e) {
			sendErrorMessage("A network error occurred while attempting to read the Minecraft skin texture located at " + skinTextureURL + "!");
		}
		return null;
	}

	public void writeFinalCompositedHeadImageToDiskForPlayerUUID(BufferedImage headImage, String playerUUIDString) {
		// BlueMap >= 3.8 (BlueMapAPI >= 2.3.0) stores player heads per map rather than in a shared directory.
		for (BlueMapMap iteratedMap : getBlueMapAPI().getMaps()) {
			logInfo(
				"Writing final composited 8x8@1x head+head2 image for player UUID " + playerUUIDString
					+ " to asset storage directory for map ID " + iteratedMap.getId() + "..."
			);
			try (OutputStream finalCompositedHeadImage = iteratedMap.getAssetStorage()
				.writeAsset("playerheads/" + playerUUIDString + ".png")) {
				ImageIO.write(headImage, "png", finalCompositedHeadImage);
			} catch (IOException e) {
				sendErrorMessage(
					"An I/O error occurred while attempting to write the composited 8x8@1x head+head2 image for "
						+ "player UUID " + playerUUIDString + "!"
				);
				sendErrorMessage("Please make sure that your filesystem permissions are set correctly!");
			}
		}
	}
}

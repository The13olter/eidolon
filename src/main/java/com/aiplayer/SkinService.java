package com.aiplayer;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * Serves PNG files from {@code config/aiplayer/skins/} over a tiny local HTTP
 * server and builds the game-profile {@code textures} property.
 *
 * <p>Players drop skins into the folder and switch them in-game with
 * {@code /ai skin set <name>}. No JSON editing is required.</p>
 */
public final class SkinService {
	private static final String SKIN_README = """
			把 64x64 的 Minecraft 皮肤 PNG 放进这个文件夹。
			文件名就是皮肤名，例如：alex.png、steve.png、my-skin.png。

			文件夹一开始是空的；没有放皮肤时 AI 使用 Minecraft 默认皮肤。
			游戏内命令：
			  /ai skin list          查看所有皮肤
			  /ai skin set alex      切换皮肤
			  /ai skin               查看当前皮肤和下载地址

			文件名以 -classic 或 -steve 结尾会使用 Steve 模型；
			以 -slim 或 -alex 结尾会使用 Alex 模型；其他使用配置里的 skinModel。
			""";

	private HttpServer server;
	private ExecutorService executor;
	private Path skinsDir;
	private String baseUrl;
	private String defaultModel = "slim";

	public void start(AiConfig config) {
		stop();
		this.skinsDir = AiConfig.skinsDirectory();
		this.defaultModel = config.skinModel;
		prepareFolder();

		String bindHost = "0.0.0.0";
		try {
			server = HttpServer.create(new InetSocketAddress(bindHost, config.skinPort), 0);
		} catch (IOException first) {
			AiPlayerMod.LOGGER.warn("Could not bind skin server to port {} ({}); using a random port",
					config.skinPort, first.getMessage());
			try {
				server = HttpServer.create(new InetSocketAddress(bindHost, 0), 0);
			} catch (IOException second) {
				AiPlayerMod.LOGGER.error("Could not start the skin HTTP server", second);
				return;
			}
		}

		server.createContext("/skin/", exchange -> {
			try {
				String rawPath = exchange.getRequestURI().getRawPath();
				String prefix = "/skin/";
				if (rawPath == null || !rawPath.startsWith(prefix)) {
					exchange.sendResponseHeaders(404, -1);
					return;
				}
				String encoded = rawPath.substring(prefix.length());
				if (encoded.toLowerCase(Locale.ROOT).endsWith(".png")) {
					encoded = encoded.substring(0, encoded.length() - 4);
				}
				String name = URLDecoder.decode(encoded, StandardCharsets.UTF_8);
				Path file = resolveSkin(name);
				if (file == null || !Files.isRegularFile(file)) {
					exchange.sendResponseHeaders(404, -1);
					return;
				}
				byte[] png = Files.readAllBytes(file);
				exchange.getResponseHeaders().set("Content-Type", "image/png");
				exchange.getResponseHeaders().set("Cache-Control", "no-cache");
				exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
				exchange.sendResponseHeaders(200, png.length);
				exchange.getResponseBody().write(png);
			} catch (Exception e) {
				AiPlayerMod.LOGGER.debug("Skin request failed", e);
				try {
					exchange.sendResponseHeaders(404, -1);
				} catch (IOException ignored) {
				}
			} finally {
				exchange.close();
			}
		});

		executor = Executors.newSingleThreadExecutor(r -> {
			Thread thread = new Thread(r, "aiplayer-skin-http");
			thread.setDaemon(true);
			return thread;
		});
		server.setExecutor(executor);
		server.start();

		String advertised = advertisedHost(config.skinHost);
		this.baseUrl = "http://" + bracket(advertised) + ":" + server.getAddress().getPort();
		AiPlayerMod.LOGGER.info("AI skins folder: {}", skinsDir.toAbsolutePath());
		AiPlayerMod.LOGGER.info("Serving AI skins at {} ({} files)", baseUrl + "/skin/", listSkins().size());
	}

	private void prepareFolder() {
		try {
			Files.createDirectories(skinsDir);
			Path readme = skinsDir.resolve("README.txt");
			if (!Files.exists(readme)) {
				Files.writeString(readme, SKIN_README, StandardCharsets.UTF_8);
			}
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not prepare skins folder {}", skinsDir, e);
		}
	}

	/** All available skin names, without the .png suffix. */
	public List<String> listSkins() {
		if (skinsDir == null || !Files.isDirectory(skinsDir)) {
			return List.of();
		}
		List<String> names = new ArrayList<>();
		try (Stream<Path> stream = Files.list(skinsDir)) {
			stream.filter(Files::isRegularFile)
					.map(path -> path.getFileName().toString())
					.filter(name -> name.toLowerCase(Locale.ROOT).endsWith(".png"))
					.map(name -> name.substring(0, name.length() - 4))
					.sorted(Comparator.comparing(String::toLowerCase))
					.forEach(names::add);
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not list skins in {}", skinsDir, e);
		}
		return names;
	}

	public String normalizeName(String name) {
		if (name == null) {
			return null;
		}
		String value = name.strip();
		if (value.toLowerCase(Locale.ROOT).endsWith(".png")) {
			value = value.substring(0, value.length() - 4);
		}
		value = value.strip();
		if (value.isEmpty() || value.contains("/") || value.contains("\\") || value.contains("..")) {
			return null;
		}
		return value;
	}

	/** Finds a skin name case-insensitively and returns its real file-name casing. */
	public String findSkin(String name) {
		String normalized = normalizeName(name);
		if (normalized == null) {
			return null;
		}
		for (String existing : listSkins()) {
			if (existing.equalsIgnoreCase(normalized)) {
				return existing;
			}
		}
		return null;
	}

	public String resolveSelected(AiConfig config) {
		String found = findSkin(config.selectedSkin);
		if (found != null) {
			return found;
		}
		String fallback = findSkin("default");
		if (fallback != null) {
			return fallback;
		}
		List<String> all = listSkins();
		return all.isEmpty() ? null : all.get(0);
	}

	public String urlFor(String skinName) {
		if (baseUrl == null || skinName == null) {
			return null;
		}
		Path file = resolveSkin(skinName);
		long version = 0L;
		try {
			if (file != null) {
				version = Files.getLastModifiedTime(file).toMillis();
			}
		} catch (IOException ignored) {
		}
		String encoded = URLEncoder.encode(skinName, StandardCharsets.UTF_8).replace("+", "%20");
		return baseUrl + "/skin/" + encoded + ".png?v=" + version;
	}

	public String texturesProperty(String skinName, String fallbackModel) {
		String url = urlFor(skinName);
		if (url == null) {
			return null;
		}
		String model = modelFor(skinName, fallbackModel);
		String json = "{\"textures\":{\"SKIN\":{\"url\":\"" + url.replace("\"", "\\\"")
				+ "\",\"metadata\":{\"model\":\"" + model + "\"}}},\"timestamp\":" + System.currentTimeMillis() + "}";
		return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

	public String modelFor(String skinName, String fallbackModel) {
		String lower = skinName == null ? "" : skinName.toLowerCase(Locale.ROOT);
		if (lower.equals("classic") || lower.equals("steve")
				|| lower.endsWith("-classic") || lower.endsWith("_classic")
				|| lower.endsWith("-steve") || lower.endsWith("_steve")) {
			return "classic";
		}
		if (lower.equals("slim") || lower.equals("alex")
				|| lower.endsWith("-slim") || lower.endsWith("_slim")
				|| lower.endsWith("-alex") || lower.endsWith("_alex")) {
			return "slim";
		}
		return "classic".equals(fallbackModel) ? "classic" : "slim";
	}

	private Path resolveSkin(String name) {
		String normalized = normalizeName(name);
		if (normalized == null || skinsDir == null) {
			return null;
		}
		Path path = skinsDir.resolve(normalized + ".png").normalize();
		return path.getParent() != null && path.getParent().equals(skinsDir.normalize()) ? path : null;
	}

	public String getBaseUrl() {
		return baseUrl;
	}

	public Path getSkinsDirectory() {
		return skinsDir;
	}

	private static String advertisedHost(String configured) {
		if (configured != null && !configured.isBlank()
				&& !configured.equalsIgnoreCase("auto")
				&& !configured.equals("0.0.0.0")) {
			return configured.strip();
		}
		try {
			for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
				if (!network.isUp() || network.isLoopback() || network.isVirtual()) {
					continue;
				}
				for (InetAddress address : Collections.list(network.getInetAddresses())) {
					if (address instanceof Inet4Address && !address.isLoopbackAddress()
							&& address.isSiteLocalAddress()) {
						return address.getHostAddress();
					}
				}
			}
		} catch (Exception e) {
			AiPlayerMod.LOGGER.debug("Could not detect a LAN address", e);
		}
		return "127.0.0.1";
	}

	private static String bracket(String host) {
		return host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
	}

	public void stop() {
		if (server != null) {
			try {
				server.stop(0);
			} catch (Exception e) {
				AiPlayerMod.LOGGER.debug("Error stopping skin server", e);
			}
			server = null;
		}
		if (executor != null) {
			executor.shutdownNow();
			executor = null;
		}
		baseUrl = null;
	}
}

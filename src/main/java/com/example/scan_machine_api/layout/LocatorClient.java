package com.example.scan_machine_api.layout;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.example.scan_machine_api.layout.FloorData.MachineShape;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read-only client for the Machine Locator of Production Control. Everything is cached: the
 * drawings change rarely, and the scanner must not wait on (or load) that server every scan.
 */
@Component
public class LocatorClient {

	private static final Duration DATA_TTL = Duration.ofMinutes(10);
	private static final Duration IMAGE_TTL = Duration.ofHours(1);

	private final String apiUrl;
	private final String imageBaseUrl;
	private final HttpClient http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(5))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	private final JsonMapper json = JsonMapper.builder().build();

	private volatile Cached<List<FloorData>> floors;
	private final Map<String, Cached<byte[]>> images = new ConcurrentHashMap<>();

	public LocatorClient(
			@Value("${locator.api-url:http://192.168.122.16:9100}") String apiUrl,
			@Value("${locator.image-base-url:http://192.168.122.16:6001}") String imageBaseUrl) {
		this.apiUrl = trimSlash(apiUrl);
		this.imageBaseUrl = trimSlash(imageBaseUrl);
	}

	/** All floors with their machine outlines. */
	public synchronized List<FloorData> floors() {
		Cached<List<FloorData>> c = floors;
		if (c != null && c.fresh(DATA_TTL)) {
			return c.value;
		}
		List<FloorData> list = new ArrayList<>();
		for (JsonNode f : getJson("/api/machine-locator/floors")) {
			String id = str(f.path("id"), "");
			list.add(parseFloor(f, getJson("/api/machine-locator/floors/" + encodePath(id))));
		}
		floors = new Cached<>(list);
		return list;
	}

	/** The floor's full PNG (a few MB). */
	public byte[] image(FloorData floor) {
		Cached<byte[]> c = images.get(floor.id());
		if (c != null && c.fresh(IMAGE_TTL)) {
			return c.value;
		}
		String url = floor.imageUrl().matches("^https?://.*") ? floor.imageUrl()
				: imageBaseUrl + "/" + floor.imageUrl().replaceFirst("^/+", "");
		byte[] bytes = send(url, HttpResponse.BodyHandlers.ofByteArray(), Duration.ofSeconds(30));
		images.put(floor.id(), new Cached<>(bytes));
		return bytes;
	}

	private JsonNode getJson(String path) {
		String body = send(apiUrl + path, HttpResponse.BodyHandlers.ofString(), Duration.ofSeconds(15));
		return json.readTree(body);
	}

	private <T> T send(String url, HttpResponse.BodyHandler<T> handler, Duration timeout) {
		HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET().build();
		try {
			HttpResponse<T> resp = http.send(req, handler);
			if (resp.statusCode() / 100 != 2) {
				throw new LocatorException("Machine Locator trả lỗi " + resp.statusCode() + " cho " + url);
			}
			return resp.body();
		} catch (IOException e) {
			throw new LocatorException("Không gọi được Machine Locator: " + e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new LocatorException("Bị ngắt khi gọi Machine Locator", e);
		}
	}

	/**
	 * {@code m} maps a code to {@code b}: boxes [x, y, w, h], and optionally {@code p}: for each box
	 * a list of polygons, each a list of [x, y] points. A box without a usable polygon is drawn as
	 * its rectangle, as the web page does.
	 */
	static FloorData parseFloor(JsonNode listItem, JsonNode detail) {
		Map<String, MachineShape> shapes = new HashMap<>();
		JsonNode m = detail.path("m");
		for (Map.Entry<String, JsonNode> e : m.properties()) {
			JsonNode boxes = e.getValue().path("b");
			JsonNode polys = e.getValue().path("p");
			List<double[]> out = new ArrayList<>();
			double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
			for (int i = 0; i < boxes.size(); i++) {
				JsonNode b = boxes.get(i);
				double x = b.get(0).asDouble(), y = b.get(1).asDouble();
				double w = Math.max(b.get(2).asDouble(), 0.5), h = Math.max(b.get(3).asDouble(), 0.5);
				minX = Math.min(minX, x);
				minY = Math.min(minY, y);
				maxX = Math.max(maxX, x + w);
				maxY = Math.max(maxY, y + h);
				List<double[]> fromP = polygons(polys.path(i));
				if (fromP.isEmpty()) {
					out.add(new double[] { x, y, x + w, y, x + w, y + h, x, y + h });
				} else {
					out.addAll(fromP);
				}
			}
			if (!out.isEmpty()) {
				shapes.put(FloorData.normalize(e.getKey()), new MachineShape(out, minX, minY, maxX, maxY));
			}
		}
		JsonNode crop = detail.path("crop");
		return new FloorData(
				str(listItem.path("id"), ""),
				str(listItem.path("drawingTitle"), str(listItem.path("name"), "")),
				str(listItem.path("imageUrl"), ""),
				detail.path("version").isNumber() ? detail.path("version").asLong() : 0,
				new double[] { crop.get(0).asDouble(), crop.get(1).asDouble(), crop.get(2).asDouble(), crop.get(3).asDouble() },
				detail.path("ppp").asDouble(),
				shapes);
	}

	private static List<double[]> polygons(JsonNode forBox) {
		List<double[]> out = new ArrayList<>();
		if (!forBox.isArray()) {
			return out;
		}
		for (JsonNode poly : forBox) {
			if (!poly.isArray()) {
				continue;
			}
			List<Double> pts = new ArrayList<>();
			for (JsonNode pt : poly) {
				if (pt.isArray() && pt.size() >= 2 && pt.get(0).isNumber() && pt.get(1).isNumber()) {
					pts.add(pt.get(0).asDouble());
					pts.add(pt.get(1).asDouble());
				}
			}
			if (pts.size() >= 6) {
				out.add(pts.stream().mapToDouble(Double::doubleValue).toArray());
			}
		}
		return out;
	}

	private static String str(JsonNode n, String def) {
		return n == null || n.isMissingNode() || n.isNull() ? def : n.asString();
	}

	private static String encodePath(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static String trimSlash(String s) {
		return s.replaceAll("/+$", "");
	}

	private record Cached<T>(T value, long at) {
		Cached(T value) {
			this(value, System.currentTimeMillis());
		}

		boolean fresh(Duration ttl) {
			return System.currentTimeMillis() - at < ttl.toMillis();
		}
	}

	public static class LocatorException extends RuntimeException {
		public LocatorException(String message) {
			super(message);
		}

		public LocatorException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}

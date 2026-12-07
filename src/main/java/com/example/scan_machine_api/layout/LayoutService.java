package com.example.scan_machine_api.layout;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.springframework.stereotype.Service;

import com.example.scan_machine_api.asset.AssetRepository;
import com.example.scan_machine_api.asset.MachineDto;

/** Builds the floor-plan picture of one area for the scanner. */
@Service
public class LayoutService {

	/** Longest side of the area picture. The C72 screen is 720 px wide; the rest is for zooming in. */
	static final int MAX_SIDE = 1000;

	private final AssetRepository repo;
	private final LocatorClient locator;

	// The small PNGs are cheap to keep and costly to make (decoding the 4800 px floor PNG).
	private final Map<String, byte[]> images = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
			return size() > 100;
		}
	});

	public LayoutService(AssetRepository repo, LocatorClient locator) {
		this.repo = repo;
		this.locator = locator;
	}

	/** Null when none of the area's machines is drawn on any floor. */
	public AreaPlan plan(String factory, String positionAA) {
		List<String> codes = repo.findMachines(factory, positionAA).stream().map(MachineDto::machineCode).toList();
		return codes.isEmpty() ? null : AreaPlan.of(locator.floors(), codes, MAX_SIDE);
	}

	public byte[] image(AreaPlan plan) {
		int[] r = plan.region();
		String key = plan.floor().id() + "|" + plan.floor().version() + "|" + r[0] + "," + r[1] + "," + r[2] + "," + r[3]
				+ "|" + plan.width();
		byte[] cached = images.get(key);
		if (cached != null) {
			return cached;
		}
		byte[] png = render(locator.image(plan.floor()), plan);
		images.put(key, png);
		return png;
	}

	/** Decodes only the area's region of the floor PNG, then scales it to the plan's size. */
	static byte[] render(byte[] floorPng, AreaPlan plan) {
		try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(floorPng))) {
			Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
			if (!readers.hasNext()) {
				throw new IOException("Ảnh mặt bằng không đọc được");
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(in);
				int[] r = plan.region();
				Rectangle region = new Rectangle(r[0], r[1], r[2], r[3])
						.intersection(new Rectangle(0, 0, reader.getWidth(0), reader.getHeight(0)));
				if (region.isEmpty()) {
					throw new IOException("Khu vực nằm ngoài ảnh mặt bằng");
				}
				ImageReadParam param = reader.getDefaultReadParam();
				param.setSourceRegion(region);
				// Skip pixels while decoding when the picture shrinks a lot; the final scale smooths it.
				int step = Math.max(1, (int) Math.floor(1 / plan.scale() / 2));
				param.setSourceSubsampling(step, step, 0, 0);
				BufferedImage part = reader.read(0, param);

				BufferedImage out = new BufferedImage(plan.width(), plan.height(), BufferedImage.TYPE_INT_RGB);
				Graphics2D g = out.createGraphics();
				try {
					g.setColor(java.awt.Color.WHITE);
					g.fillRect(0, 0, plan.width(), plan.height());
					g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
					g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
					// The region may have been clipped at the image edge: keep the plan's coordinates.
					int dx = (int) Math.round((region.x - r[0]) * plan.scale());
					int dy = (int) Math.round((region.y - r[1]) * plan.scale());
					int dw = (int) Math.round(region.width * plan.scale());
					int dh = (int) Math.round(region.height * plan.scale());
					g.drawImage(part, dx, dy, dw, dh, null);
				} finally {
					g.dispose();
				}
				ByteArrayOutputStream bytes = new ByteArrayOutputStream();
				ImageIO.write(out, "png", bytes);
				return bytes.toByteArray();
			} finally {
				reader.dispose();
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}

package com.example.scan_machine_api.layout;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.example.scan_machine_api.layout.FloorData.MachineShape;

/**
 * The part of a floor drawing that shows one area: a pixel region of the floor PNG, scaled down
 * to at most {@code maxSide} pixels, and every machine outline moved into that small image.
 *
 * @param region [x, y, w, h] in pixels of the full floor PNG
 * @param shapes machine code as stored in the asset table, to polygons [x0, y0, x1, y1, ...] in
 *               pixels of the small image
 */
public record AreaPlan(FloorData floor, int[] region, int width, int height, double scale,
		Map<String, List<double[]>> shapes) {

	/** Space around the machines, in points (1 pt is about 2 cm on these A3 drawings at 1:500). */
	static final double MIN_MARGIN = 20;

	/**
	 * Picks the floor that holds most of {@code machineCodes}; null when no floor has any of them.
	 */
	public static AreaPlan of(List<FloorData> floors, List<String> machineCodes, int maxSide) {
		FloorData best = null;
		int bestCount = 0;
		for (FloorData f : floors) {
			int n = 0;
			for (String c : machineCodes) {
				if (f.shapes().containsKey(FloorData.normalize(c))) {
					n++;
				}
			}
			if (n > bestCount) {
				best = f;
				bestCount = n;
			}
		}
		return best == null ? null : of(best, machineCodes, maxSide);
	}

	static AreaPlan of(FloorData floor, List<String> machineCodes, int maxSide) {
		Map<String, MachineShape> found = new LinkedHashMap<>();
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (String code : machineCodes) {
			MachineShape s = floor.shapes().get(FloorData.normalize(code));
			if (s == null) {
				continue;
			}
			found.put(code, s);
			minX = Math.min(minX, s.minX());
			minY = Math.min(minY, s.minY());
			maxX = Math.max(maxX, s.maxX());
			maxY = Math.max(maxY, s.maxY());
		}
		if (found.isEmpty()) {
			return null;
		}

		double[] crop = floor.crop();
		double margin = Math.max(MIN_MARGIN, 0.12 * Math.max(maxX - minX, maxY - minY));
		double x0 = Math.max(crop[0], minX - margin);
		double y0 = Math.max(crop[1], minY - margin);
		double x1 = Math.min(crop[0] + crop[2], maxX + margin);
		double y1 = Math.min(crop[1] + crop[3], maxY + margin);

		double ppp = floor.ppp();
		int rx = (int) Math.floor((x0 - crop[0]) * ppp);
		int ry = (int) Math.floor((y0 - crop[1]) * ppp);
		int rw = Math.max(1, (int) Math.ceil((x1 - crop[0]) * ppp) - rx);
		int rh = Math.max(1, (int) Math.ceil((y1 - crop[1]) * ppp) - ry);
		double scale = Math.min(1.0, (double) maxSide / Math.max(rw, rh));
		int w = Math.max(1, (int) Math.round(rw * scale));
		int h = Math.max(1, (int) Math.round(rh * scale));

		Map<String, List<double[]>> shapes = new LinkedHashMap<>();
		found.forEach((code, s) -> shapes.put(code, s.polygons().stream().map(poly -> {
			double[] out = new double[poly.length];
			for (int i = 0; i < poly.length; i += 2) {
				out[i] = round1(((poly[i] - crop[0]) * ppp - rx) * scale);
				out[i + 1] = round1(((poly[i + 1] - crop[1]) * ppp - ry) * scale);
			}
			return out;
		}).toList()));

		return new AreaPlan(floor, new int[] { rx, ry, rw, rh }, w, h, scale, shapes);
	}

	private static double round1(double v) {
		return Math.round(v * 10) / 10.0;
	}
}

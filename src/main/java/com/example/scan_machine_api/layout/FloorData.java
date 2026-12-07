package com.example.scan_machine_api.layout;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One floor drawing from the Machine Locator (Production Control, port 9100).
 *
 * Coordinates are PDF points. The PNG covers only {@code crop} = [x, y, w, h] of the page, at
 * {@code ppp} pixels per point, so pixel = (point - crop origin) * ppp.
 *
 * @param shapes machine code (normalized, see {@link #normalize}) to its outline
 */
public record FloorData(String id, String name, String imageUrl, long version,
		double[] crop, double ppp, Map<String, MachineShape> shapes) {

	/** Outline of one machine: closed polygons as [x0, y0, x1, y1, ...] in points, plus their bounding box. */
	public record MachineShape(List<double[]> polygons, double minX, double minY, double maxX, double maxY) {
	}

	private static final Pattern CODE = Pattern.compile("^([AL])-?(\\d{2,5})$");

	/**
	 * Same rule as the locator web page: "a 1039", "A1039" and "A-1039" all become "A-1039".
	 * Codes of another shape are only upper-cased and stripped of spaces.
	 */
	public static String normalize(String code) {
		if (code == null) {
			return "";
		}
		String c = code.toUpperCase().replaceAll("\\s+", "");
		Matcher m = CODE.matcher(c);
		return m.matches() ? m.group(1) + "-" + m.group(2) : c;
	}
}

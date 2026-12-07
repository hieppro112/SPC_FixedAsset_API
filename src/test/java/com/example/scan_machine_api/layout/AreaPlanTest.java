package com.example.scan_machine_api.layout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AreaPlanTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	// Trimmed copy of the real factoryA-f1 response: A-1039 has a polygon, A-006 only a box.
	private static FloorData floorA() {
		JsonNode item = JSON.readTree("""
				{"id":"factoryA-f1","name":"Fac A","drawingTitle":"Factory A, tầng 1",
				 "imageUrl":"assets/machine-locator/factory-a-f1.png"}""");
		JsonNode detail = JSON.readTree("""
				{"id":"factoryA-f1","crop":[60,89,1084,664],"page":[1190.55,841.89],"ppp":4.4444,"version":53,
				 "m":{
				  "A-1039":{"b":[[305.7,254.9,14.5,59.8]],
				            "p":[[[[305.7,309],[305.7,314.7],[320.2,314.7],[320.2,299.9],[316.5,254.9],[310.4,254.9]]]],
				            "fit":["tight"]},
				  "A-006":{"b":[[991.7,611.9,10.7,15.4]],"fit":["rect"]}
				 }}""");
		return LocatorClient.parseFloor(item, detail);
	}

	private static FloorData floorB() {
		return LocatorClient.parseFloor(JSON.readTree("{\"id\":\"factoryB-f1\",\"name\":\"Fac B\",\"imageUrl\":\"b.png\"}"),
				JSON.readTree("{\"crop\":[0,0,100,100],\"ppp\":1,\"version\":1,\"m\":{\"A-1288\":{\"b\":[[1,1,2,2]]}}}"));
	}

	@Test
	void normalize_matchesWebRule() {
		assertEquals("A-1039", FloorData.normalize("a 1039"));
		assertEquals("A-1039", FloorData.normalize("A1039"));
		assertEquals("L-77", FloorData.normalize(" L-77 "));
		assertEquals("XYZ-1", FloorData.normalize("xyz-1"));
	}

	@Test
	void parse_boxWithoutPolygonBecomesRectangle() {
		FloorData f = floorA();
		assertEquals("Factory A, tầng 1", f.name());
		assertEquals(53, f.version());
		double[] rect = f.shapes().get("A-006").polygons().get(0);
		assertArrayEquals(new double[] { 991.7, 611.9, 1002.4, 611.9, 1002.4, 627.3, 991.7, 627.3 }, rect, 1e-9);
		assertEquals(12, f.shapes().get("A-1039").polygons().get(0).length);
	}

	@Test
	void picksFloorWithMostMachines() {
		AreaPlan p = AreaPlan.of(List.of(floorB(), floorA()), List.of("A-1039", "A-006", "A-9999"), 1000);
		assertEquals("factoryA-f1", p.floor().id());
		assertEquals(List.of("A-1039", "A-006"), List.copyOf(p.shapes().keySet()));
	}

	@Test
	void noFloorHasTheMachines_returnsNull() {
		assertNull(AreaPlan.of(List.of(floorA(), floorB()), List.of("A-9999"), 1000));
	}

	@Test
	void shapesLandInsideThePicture() {
		AreaPlan p = AreaPlan.of(List.of(floorA()), List.of("A-1039"), 1000);
		int[] r = p.region();
		// Machine at x 305.7..320.2 pt; region starts 20 pt margin before it: (285.7 - 60) * 4.4444
		assertEquals((int) Math.floor((305.7 - 20 - 60) * 4.4444), r[0]);
		assertTrue(p.width() <= 1000 && p.height() <= 1000);
		for (double[] poly : p.shapes().get("A-1039")) {
			for (int i = 0; i < poly.length; i += 2) {
				assertTrue(poly[i] >= 0 && poly[i] <= p.width(), "x " + poly[i]);
				assertTrue(poly[i + 1] >= 0 && poly[i + 1] <= p.height(), "y " + poly[i + 1]);
			}
		}
	}

	@Test
	void largeAreaIsScaledDown() {
		AreaPlan p = AreaPlan.of(List.of(floorA()), List.of("A-1039", "A-006"), 500);
		assertEquals(500, Math.max(p.width(), p.height()));
		assertTrue(p.scale() < 1);
	}
}

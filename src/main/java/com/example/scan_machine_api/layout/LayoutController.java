package com.example.scan_machine_api.layout;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.scan_machine_api.layout.LocatorClient.LocatorException;

/**
 * Floor-plan picture of an area, taken from the Machine Locator drawings. 404 means the area's
 * machines are not drawn anywhere: the app then shows its list only.
 */
@RestController
@RequestMapping("/api/areas/layout")
public class LayoutController {

	/** Shapes are polygons [x0, y0, x1, y1, ...] in pixels of the picture, keyed by MachineCode. */
	public record LayoutDto(String floorId, String floorName, long version, int width, int height,
			Map<String, List<double[]>> shapes) {
	}

	private final LayoutService service;

	public LayoutController(LayoutService service) {
		this.service = service;
	}

	@GetMapping
	public ResponseEntity<LayoutDto> layout(@RequestParam String factory, @RequestParam String positionAA) {
		AreaPlan p = service.plan(factory, positionAA);
		if (p == null) {
			return ResponseEntity.notFound().build();
		}
		return ResponseEntity.ok(new LayoutDto(p.floor().id(), p.floor().name(), p.floor().version(),
				p.width(), p.height(), p.shapes()));
	}

	@GetMapping("/image")
	public ResponseEntity<byte[]> image(@RequestParam String factory, @RequestParam String positionAA) {
		AreaPlan p = service.plan(factory, positionAA);
		if (p == null) {
			return ResponseEntity.notFound().build();
		}
		return ResponseEntity.ok()
				.contentType(MediaType.IMAGE_PNG)
				.cacheControl(CacheControl.maxAge(10, TimeUnit.MINUTES))
				.body(service.image(p));
	}

	@ExceptionHandler(LocatorException.class)
	public ResponseEntity<Map<String, String>> locatorDown(LocatorException e) {
		return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("message", e.getMessage()));
	}
}

"""Custom polygon geofence helpers (Ray-Casting point-in-polygon)."""

import json
import math
from collections.abc import Callable
from typing import Any


MIN_POLYGON_POINTS = 3
MAX_POLYGON_POINTS = 30


def parse_polygon_points(raw: str | None) -> list[list[float]] | None:
    """Parse stored JSON text into a list of [lat, lon] pairs, or None."""
    if not raw:
        return None
    try:
        parsed = json.loads(raw)
    except (TypeError, ValueError):
        return None
    if not isinstance(parsed, list) or len(parsed) < MIN_POLYGON_POINTS:
        return None
    points: list[list[float]] = []
    for item in parsed:
        if not isinstance(item, (list, tuple)) or len(item) != 2:
            return None
        try:
            lat = float(item[0])
            lon = float(item[1])
        except (TypeError, ValueError):
            return None
        if not (math.isfinite(lat) and math.isfinite(lon)):
            return None
        if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
            return None
        points.append([lat, lon])
    return points if len(points) >= MIN_POLYGON_POINTS else None


def validate_polygon_points(
    points: list[list[float]] | None,
) -> list[list[float]] | None:
    """Validate 3..30 finite [lat, lon] coordinate pairs."""
    if points is None:
        return None
    if len(points) < MIN_POLYGON_POINTS or len(points) > MAX_POLYGON_POINTS:
        raise ValueError(
            f"polygon_points must contain between {MIN_POLYGON_POINTS} and {MAX_POLYGON_POINTS} points"
        )
    cleaned: list[list[float]] = []
    for pair in points:
        if len(pair) != 2:
            raise ValueError("Each polygon point must be a [latitude, longitude] pair")
        lat, lon = float(pair[0]), float(pair[1])
        if not (math.isfinite(lat) and math.isfinite(lon)):
            raise ValueError("Polygon coordinates must be finite numbers")
        if not (-90.0 <= lat <= 90.0):
            raise ValueError("Polygon latitude must be between -90 and 90")
        if not (-180.0 <= lon <= 180.0):
            raise ValueError("Polygon longitude must be between -180 and 180")
        cleaned.append([lat, lon])
    return cleaned


def polygon_centroid(points: list[list[float]]) -> tuple[float, float]:
    """Return the arithmetic centroid (lat, lon) of polygon vertices."""
    if not points:
        raise ValueError("polygon_points cannot be empty")
    count = len(points)
    lat = sum(p[0] for p in points) / count
    lon = sum(p[1] for p in points) / count
    return lat, lon


def point_in_polygon(lat: float, lon: float, points: list[list[float]]) -> bool:
    """Determine if (lat, lon) lies inside the polygon using Ray-Casting."""
    if len(points) < MIN_POLYGON_POINTS:
        return False
    inside = False
    n = len(points)
    j = n - 1
    for i in range(n):
        yi, xi = points[i][0], points[i][1]
        yj, xj = points[j][0], points[j][1]
        intersects = ((yi > lat) != (yj > lat)) and (
            lon < (xj - xi) * (lat - yi) / (yj - yi) + xi
        )
        if intersects:
            inside = not inside
        j = i
    return inside


def is_point_in_geofence(
    lat: float,
    lon: float,
    geofence: Any,
    haversine_fn: Callable[[float, float, float, float], float],
) -> bool:
    """Check membership using polygon Ray-Casting when present, else Haversine circle."""
    polygon = parse_polygon_points(getattr(geofence, "polygon_points_json", None))
    if polygon is not None:
        return point_in_polygon(lat, lon, polygon)
    return (
        haversine_fn(lat, lon, geofence.latitude, geofence.longitude)
        <= geofence.radius_meters
    )

from types import SimpleNamespace
from typing import Any

from fastapi.testclient import TestClient

from app.services.polygon_geofence import (
    is_point_in_geofence,
    point_in_polygon,
    polygon_centroid,
)


def _create_family(client: TestClient, suffix: str) -> dict[str, Any]:
    parent_res = client.post(
        "/auth/register",
        json={
            "name": f"Poly Parent {suffix}",
            "email": f"poly_parent_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "PARENT",
            "family_name": f"Poly Family {suffix}",
        },
    )
    child_res = client.post(
        "/auth/register",
        json={
            "name": f"Poly Child {suffix}",
            "email": f"poly_child_{suffix}@example.com",
            "password": "StrongPassword123",
            "role": "CHILD",
        },
    )
    assert parent_res.status_code == 201
    assert child_res.status_code == 201
    parent_headers = {"Authorization": f"Bearer {parent_res.json()['access_token']}"}
    child_headers = {"Authorization": f"Bearer {child_res.json()['access_token']}"}
    code = client.post("/family/pairing-code", headers=parent_headers).json()[
        "pairing_code"
    ]
    paired = client.post(
        "/family/pair",
        json={"pairing_code": code, "device_name": "Poly phone"},
        headers=child_headers,
    )
    assert paired.status_code == 201
    return {
        "parent_headers": parent_headers,
        "child_headers": child_headers,
        "child_id": child_res.json()["user"]["id"],
        "device_id": paired.json()["device_id"],
    }


def test_ray_casting_square_and_concave_l_shape():
    square = [
        [10.0, 76.0],
        [10.0, 76.1],
        [10.1, 76.1],
        [10.1, 76.0],
    ]
    assert point_in_polygon(10.05, 76.05, square) is True
    assert point_in_polygon(10.2, 76.05, square) is False
    c_lat, c_lon = polygon_centroid(square)
    assert round(c_lat, 2) == 10.05
    assert round(c_lon, 2) == 76.05

    # Concave L-shape polygon (missing top-right quadrant)
    l_shape = [
        [0.0, 0.0],
        [2.0, 0.0],
        [2.0, 1.0],
        [1.0, 1.0],
        [1.0, 2.0],
        [0.0, 2.0],
    ]
    assert point_in_polygon(0.5, 0.5, l_shape) is True
    assert point_in_polygon(1.5, 0.5, l_shape) is True
    assert point_in_polygon(0.5, 1.5, l_shape) is True
    # Hollow corner of the L-shape must be outside
    assert point_in_polygon(1.5, 1.5, l_shape) is False


def test_circle_backwards_compatibility():
    circle_zone = SimpleNamespace(
        latitude=11.25,
        longitude=75.78,
        radius_meters=200,
        polygon_points_json=None,
    )
    fake_haversine = lambda lat1, lon1, lat2, lon2: 150.0
    assert is_point_in_geofence(11.25, 75.78, circle_zone, fake_haversine) is True
    fake_far = lambda lat1, lon1, lat2, lon2: 500.0
    assert is_point_in_geofence(11.25, 75.78, circle_zone, fake_far) is False


def test_polygon_geofence_crud_and_validation(client: TestClient):
    fam = _create_family(client, "crud")
    child_id = fam["child_id"]
    parent_h = fam["parent_headers"]

    # Less than 3 points rejected with 422
    bad = client.post(
        f"/location/geofences/{child_id}",
        json={
            "name": "Bad Shape",
            "latitude": 11.25,
            "longitude": 75.78,
            "radius_meters": 200,
            "polygon_points": [[11.25, 75.78], [11.26, 75.79]],
        },
        headers=parent_h,
    )
    assert bad.status_code == 422

    # Valid polygon create computes centroid and persists polygon_points
    pts = [
        [11.25, 75.78],
        [11.25, 75.79],
        [11.26, 75.79],
        [11.26, 75.78],
    ]
    created = client.post(
        f"/location/geofences/{child_id}",
        json={
            "name": "School Campus",
            "latitude": 0.0,
            "longitude": 0.0,
            "radius_meters": 200,
            "zone_type": "SAFE",
            "polygon_points": pts,
        },
        headers=parent_h,
    )
    assert created.status_code == 201
    body = created.json()
    assert body["polygon_points"] == pts
    assert round(body["latitude"], 3) == 11.255
    assert round(body["longitude"], 3) == 75.785

    # List returns polygon_points
    listed = client.get(f"/location/geofences/{child_id}", headers=parent_h)
    assert listed.status_code == 200
    assert listed.json()[0]["polygon_points"] == pts

    # Update polygon_points updates centroid
    new_pts = [
        [11.30, 75.80],
        [11.30, 75.82],
        [11.32, 75.81],
    ]
    updated = client.patch(
        f"/location/geofences/{body['id']}",
        json={"polygon_points": new_pts},
        headers=parent_h,
    )
    assert updated.status_code == 200
    assert updated.json()["polygon_points"] == new_pts
    assert round(updated.json()["latitude"], 3) == 11.307

    # Circle geofence still returns polygon_points=None
    circle = client.post(
        f"/location/geofences/{child_id}",
        json={
            "name": "Home Circle",
            "latitude": 11.25,
            "longitude": 75.78,
            "radius_meters": 300,
            "zone_type": "SAFE",
        },
        headers=parent_h,
    )
    assert circle.status_code == 201
    assert circle.json()["polygon_points"] is None

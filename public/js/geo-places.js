const EARTH_RADIUS_KM = 6371;

export function haversineKm(lat1, lng1, lat2, lng2) {
  const toRad = (deg) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return EARTH_RADIUS_KM * c;
}

export function buildOverpassQuery(lat, lng, radiusMeters = 12000) {
  const fLat = Number(lat).toFixed(5);
  const fLng = Number(lng).toFixed(5);
  return `[out:json][timeout:12];
(
  node["amenity"="police"](around:${radiusMeters},${fLat},${fLng});
  way["amenity"="police"](around:${radiusMeters},${fLat},${fLng});
  node["amenity"="fire_station"](around:${radiusMeters},${fLat},${fLng});
  way["amenity"="fire_station"](around:${radiusMeters},${fLat},${fLng});
  node["amenity"="hospital"](around:${radiusMeters},${fLat},${fLng});
);
out center 40;`;
}

export function parseOverpassNearby(data, originLat, originLng) {
  const police = [];
  const fire = [];
  const hospital = [];

  for (const el of data?.elements || []) {
    const tags = el.tags || {};
    const lat = el.lat ?? el.center?.lat;
    const lng = el.lon ?? el.center?.lon;
    if (lat == null || lng == null) continue;

    const rawPhone =
      tags.phone || tags['contact:phone'] || tags['contact:mobile'] || tags['emergency:phone'] || '';
    const cleanPhone = String(rawPhone).split(/[;,/]/)[0].trim();
    const distanceKm = haversineKm(originLat, originLng, lat, lng);

    const item = {
      id: `${el.type}-${el.id}`,
      name:
        tags.name ||
        tags['name:en'] ||
        (tags.amenity === 'fire_station'
          ? 'Nearby Fire Station'
          : tags.amenity === 'police'
            ? 'Nearby Police Station'
            : 'Nearby Hospital'),
      amenity: tags.amenity,
      phone: cleanPhone,
      address: [tags['addr:street'], tags['addr:suburb'], tags['addr:city']].filter(Boolean).join(', '),
      lat,
      lng,
      distanceKm,
      mapsUrl: `https://maps.google.com/?q=${lat.toFixed(5)},${lng.toFixed(5)}`,
    };

    if (tags.amenity === 'police') police.push(item);
    else if (tags.amenity === 'fire_station') fire.push(item);
    else if (tags.amenity === 'hospital') hospital.push(item);
  }

  const byDist = (a, b) => a.distanceKm - b.distanceKm;
  police.sort(byDist);
  fire.sort(byDist);
  hospital.sort(byDist);

  return { police, fire, hospital };
}

export class GeoPlacesService {
  constructor() {
    this.watchId = null;
    this.position = null;
    this.nearby = { police: [], fire: [], hospital: [] };
    this.lastLookupAt = 0;
    this.lastLookupPos = null;
    this.lookupStatus = 'idle';
  }

  startWatch(onUpdate) {
    if (!navigator.geolocation) {
      this.lookupStatus = 'offline';
      onUpdate?.({ position: null, nearby: this.nearby, status: 'unavailable' });
      return;
    }

    if (this.watchId != null) return;

    this.watchId = navigator.geolocation.watchPosition(
      (pos) => {
        const speedKmh =
          pos.coords.speed != null && pos.coords.speed >= 0
            ? Math.round(pos.coords.speed * 3.6)
            : null;
        this.position = {
          lat: pos.coords.latitude,
          lng: pos.coords.longitude,
          accuracy: Math.round(pos.coords.accuracy || 0),
          speedKmh,
          timestamp: pos.timestamp,
        };
        onUpdate?.({ position: this.position, nearby: this.nearby, status: this.lookupStatus });
        this.maybeRefreshNearby(onUpdate);
      },
      () => {
        onUpdate?.({ position: this.position, nearby: this.nearby, status: 'gps_denied' });
      },
      {
        enableHighAccuracy: true,
        maximumAge: 5000,
        timeout: 12000,
      }
    );
  }

  stopWatch() {
    if (this.watchId != null && navigator.geolocation) {
      navigator.geolocation.clearWatch(this.watchId);
      this.watchId = null;
    }
  }

  async maybeRefreshNearby(onUpdate, force = false) {
    if (!this.position) return this.nearby;

    const now = Date.now();
    const movedKm = this.lastLookupPos
      ? haversineKm(
          this.lastLookupPos.lat,
          this.lastLookupPos.lng,
          this.position.lat,
          this.position.lng
        )
      : 999;

    if (!force && now - this.lastLookupAt < 10 * 60 * 1000 && movedKm < 2) {
      return this.nearby;
    }

    this.lookupStatus = 'searching';
    onUpdate?.({ position: this.position, nearby: this.nearby, status: 'searching' });

    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 7000);
      const query = buildOverpassQuery(this.position.lat, this.position.lng, 15000);
      const resp = await fetch('https://overpass-api.de/api/interpreter', {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8' },
        body: `data=${encodeURIComponent(query)}`,
        signal: controller.signal,
      });
      clearTimeout(timer);
      if (!resp.ok) throw new Error(`Overpass ${resp.status}`);
      const json = await resp.json();
      this.nearby = parseOverpassNearby(json, this.position.lat, this.position.lng);
      this.lastLookupAt = now;
      this.lastLookupPos = { lat: this.position.lat, lng: this.position.lng };
      this.lookupStatus = 'ready';
    } catch {
      this.lookupStatus = 'offline';
    }

    onUpdate?.({ position: this.position, nearby: this.nearby, status: this.lookupStatus });
    return this.nearby;
  }

  getMapsSearchUrl(kind = 'police') {
    const query = kind === 'fire' ? 'fire+station+near+me' : 'police+station+near+me';
    if (this.position) {
      return `https://www.google.com/maps/search/${query}/@${this.position.lat.toFixed(5)},${this.position.lng.toFixed(5)},14z`;
    }
    return `https://www.google.com/maps/search/${query}`;
  }
}

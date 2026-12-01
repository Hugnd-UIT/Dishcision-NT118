export interface NearbyPlace {
  name: string;
  address: string;
  distanceKm: number;
  mapsUrl: string;
}

export interface LatLng {
  lat: number;
  lng: number;
}

// Khoảng cách đường chim bay (km) giữa hai tọa độ
export function haversineKm(a: LatLng, b: LatLng): number {
  const R = 6371;
  const toRad = (d: number) => (d * Math.PI) / 180;
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const h =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

// Tìm quán bán món gần vị trí người dùng qua Google Places API (New).
// Không có key hoặc lỗi mạng → trả mảng rỗng, không làm hỏng gợi ý món.
export async function findNearbyPlaces(dishName: string, origin: LatLng, limit = 3): Promise<NearbyPlace[]> {
  const apiKey = process.env.GOOGLE_PLACES_API_KEY;
  if (!apiKey) return [];

  try {
    const response = await fetch('https://places.googleapis.com/v1/places:searchText', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Goog-Api-Key': apiKey,
        'X-Goog-FieldMask': 'places.displayName,places.formattedAddress,places.location,places.googleMapsUri',
      },
      body: JSON.stringify({
        textQuery: `${dishName} quán ăn`,
        languageCode: 'vi',
        maxResultCount: 10,
        locationBias: {
          circle: { center: { latitude: origin.lat, longitude: origin.lng }, radius: 3000 },
        },
      }),
    });
    if (!response.ok) {
      console.error(`[Places] API error: ${response.status} ${response.statusText}`);
      return [];
    }

    const data: any = await response.json();
    const places: NearbyPlace[] = (data?.places ?? [])
      .filter((p: any) => p?.location?.latitude != null && p?.location?.longitude != null)
      .map((p: any) => {
        const loc: LatLng = { lat: p.location.latitude, lng: p.location.longitude };
        return {
          name: p.displayName?.text ?? '',
          address: p.formattedAddress ?? '',
          distanceKm: Math.round(haversineKm(origin, loc) * 10) / 10,
          mapsUrl: p.googleMapsUri ?? '',
        };
      });

    // Sắp xếp theo khoảng cách thật, lấy số lượng cần
    return places.sort((a, b) => a.distanceKm - b.distanceKm).slice(0, limit);
  } catch (error) {
    console.error('[Places] Call failed:', error);
    return [];
  }
}

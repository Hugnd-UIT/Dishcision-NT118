import { Response } from 'express';
import { prisma } from '../config/prisma';
import { successResponse, errorResponse } from '../utils/response';
import { parsePositiveInt } from '../utils/http';
import { AuthRequest } from '../middlewares/auth.middleware';
import { logActivity } from '../utils/audit';

interface GeminiCallResult {
  suggestions: any[] | null;
  usageMetadata: {
    promptTokenCount: number;
    candidatesTokenCount: number;
    totalTokenCount: number;
  };
  latencyMs: number;
  isFormatValid: boolean;
}

interface NearbyPlace {
  name: string;
  lat: number;
  lng: number;
  address?: string;
  cuisine?: string;
  distanceKm: number;
}

export function calculateHaversineDistanceKm(
  lat1: number,
  lon1: number,
  lat2: number,
  lon2: number
): number {
  const earthRadiusKm = 6371;
  const dLat = ((lat2 - lat1) * Math.PI) / 180;
  const dLon = ((lon2 - lon1) * Math.PI) / 180;
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos((lat1 * Math.PI) / 180) *
      Math.cos((lat2 * Math.PI) / 180) *
      Math.sin(dLon / 2) *
      Math.sin(dLon / 2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return Math.round(earthRadiusKm * c * 10) / 10;
}

export async function fetchNearbyRestaurantsOSM(
  lat: number,
  lon: number,
  radiusKm: number = 3
): Promise<NearbyPlace[]> {
  const safeRadius = Math.min(Math.max(radiusKm, 0.5), 20);
  const dLat = safeRadius / 111.0;
  const dLon = safeRadius / (111.0 * Math.cos((lat * Math.PI) / 180));
  const left = lon - dLon;
  const top = lat + dLat;
  const right = lon + dLon;
  const bottom = lat - dLat;

  const places: NearbyPlace[] = [];
  const seen = new Set<string>();

  // 1. Thử truy vấn Overpass API với bounding box
  try {
    const ql = `[out:json][timeout:5];(node["amenity"~"restaurant|fast_food|cafe"](${bottom.toFixed(5)},${left.toFixed(5)},${top.toFixed(5)},${right.toFixed(5)}););out 30;`;
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), 4000);
    const resp = await fetch('https://overpass-api.de/api/interpreter', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/x-www-form-urlencoded',
        'User-Agent': 'DishcisionApp/1.0',
      },
      body: `data=${encodeURIComponent(ql)}`,
      signal: controller.signal,
    });
    clearTimeout(timeoutId);

    if (resp.ok) {
      const data: any = await resp.json();
      for (const elem of data.elements || []) {
        const name = elem.tags?.name;
        const placeLat = elem.lat || elem.center?.lat;
        const placeLon = elem.lon || elem.center?.lon;
        if (name && placeLat && placeLon && !seen.has(name.toLowerCase())) {
          seen.add(name.toLowerCase());
          const dist = calculateHaversineDistanceKm(lat, lon, placeLat, placeLon);
          if (dist <= safeRadius) {
            places.push({
              name,
              lat: placeLat,
              lng: placeLon,
              cuisine: elem.tags?.cuisine || elem.tags?.amenity || 'Ẩm thực',
              address: [elem.tags?.['addr:housenumber'], elem.tags?.['addr:street']].filter(Boolean).join(' ') || undefined,
              distanceKm: dist,
            });
          }
        }
      }
    }
  } catch (_err) {
    // Overpass gặp sự cố hoặc timeout thì chuyển tiếp sang Nominatim
  }

  // 2. Nếu Overpass tìm thấy dưới 5 quán thì bổ sung qua Nominatim OpenStreetMap
  if (places.length < 5) {
    try {
      const viewbox = `${left.toFixed(5)},${top.toFixed(5)},${right.toFixed(5)},${bottom.toFixed(5)}`;
      const url = `https://nominatim.openstreetmap.org/search?format=json&q=nh%C3%A0+h%C3%A0ng&viewbox=${viewbox}&bounded=1&limit=25`;
      const controller = new AbortController();
      const timeoutId = setTimeout(() => controller.abort(), 4000);
      const resp = await fetch(url, {
        headers: {
          'User-Agent': 'DishcisionApp/1.0 (contact@dishcision.com)',
        },
        signal: controller.signal,
      });
      clearTimeout(timeoutId);

      if (resp.ok) {
        const list: any[] = ((await resp.json()) as any[]) || [];
        for (const item of list) {
          const rawName = item.name || item.display_name?.split(',')[0];
          const placeLat = parseFloat(item.lat);
          const placeLon = parseFloat(item.lon);
          if (rawName && placeLat && placeLon && !seen.has(rawName.toLowerCase())) {
            seen.add(rawName.toLowerCase());
            const dist = calculateHaversineDistanceKm(lat, lon, placeLat, placeLon);
            if (dist <= safeRadius) {
              places.push({
                name: rawName,
                lat: placeLat,
                lng: placeLon,
                address: item.display_name,
                distanceKm: dist,
              });
            }
          }
        }
      }
    } catch (_err) {
      // Nominatim timeout hoặc gặp lỗi
    }
  }

  // Sắp xếp các quán từ gần nhất đến xa nhất và lấy tối đa 20 quán
  places.sort((a, b) => a.distanceKm - b.distanceKm);
  return places.slice(0, 20);
}

async function callGeminiAI(prompt: string): Promise<GeminiCallResult> {
  const startTime = Date.now();
  const apiKey = process.env.AI_KEY;
  if (!apiKey) {
    return {
      suggestions: null,
      usageMetadata: { promptTokenCount: 0, candidatesTokenCount: 0, totalTokenCount: 0 },
      latencyMs: 0,
      isFormatValid: false,
    };
  }

  try {
    const url = `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${apiKey}`;
    const response = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        contents: [{ parts: [{ text: prompt }] }],
        generationConfig: {
          temperature: 0.7,
          responseMimeType: 'application/json',
        },
      }),
    });

    const latencyMs = Date.now() - startTime;

    if (!response.ok) {
      console.error(`[AI] Gemini API error: ${response.status} ${response.statusText}`);
      return {
        suggestions: null,
        usageMetadata: { promptTokenCount: 0, candidatesTokenCount: 0, totalTokenCount: 0 },
        latencyMs,
        isFormatValid: false,
      };
    }

    const data: any = await response.json();
    const rawText = data?.candidates?.[0]?.content?.parts?.[0]?.text;
    if (!rawText) {
      return {
        suggestions: null,
        usageMetadata: { promptTokenCount: 0, candidatesTokenCount: 0, totalTokenCount: 0 },
        latencyMs,
        isFormatValid: false,
      };
    }

    const promptTokens = data?.usageMetadata?.promptTokenCount ?? Math.round(prompt.length / 3.5);
    const completionTokens = data?.usageMetadata?.candidatesTokenCount ?? Math.round(rawText.length / 3.5);
    const totalTokens = data?.usageMetadata?.totalTokenCount ?? (promptTokens + completionTokens);

    const usageMetadata = {
      promptTokenCount: promptTokens,
      candidatesTokenCount: completionTokens,
      totalTokenCount: totalTokens,
    };

    const cleaned = rawText.replace(/```json/g, '').replace(/```/g, '').trim();
    let parsed: any = null;
    let isFormatValid = false;
    try {
      parsed = JSON.parse(cleaned);
      if (Array.isArray(parsed) && parsed.length > 0 && parsed[0]?.dishName) {
        isFormatValid = true;
      }
    } catch {
      isFormatValid = false;
    }

    return {
      suggestions: isFormatValid ? parsed : null,
      usageMetadata,
      latencyMs,
      isFormatValid,
    };
  } catch (error) {
    console.error('[AI] Call to Gemini failed:', error);
    return {
      suggestions: null,
      usageMetadata: { promptTokenCount: 0, candidatesTokenCount: 0, totalTokenCount: 0 },
      latencyMs: Date.now() - startTime,
      isFormatValid: false,
    };
  }
}

// ── POST /ai/food-decide ──────────────────

export async function foodDecide(req: AuthRequest, res: Response): Promise<void> {
  const userId = req.user?.userId;
  const { mood, budget, companions, craving, foodPreference, userLat, userLng, maxDistanceKm } = req.body;

  let modelUsed = 'gemini-2.5-flash';
  let suggestions: any[] | null = null;
  let metrics = {
    promptTokens: 0,
    completionTokens: 0,
    totalTokens: 0,
    latencyMs: 0,
    isFormatValid: false,
  };

  const parsedLat = typeof userLat === 'number' ? userLat : parseFloat(String(userLat || ''));
  const parsedLng = typeof userLng === 'number' ? userLng : parseFloat(String(userLng || ''));
  const radiusKm = typeof maxDistanceKm === 'number' ? maxDistanceKm : (parseFloat(String(maxDistanceKm || '')) || 3);
  const hasGps = !isNaN(parsedLat) && !isNaN(parsedLng) && parsedLat !== 0 && parsedLng !== 0;

  let candidatePlaces: NearbyPlace[] = [];
  if (hasGps) {
    try {
      candidatePlaces = await fetchNearbyRestaurantsOSM(parsedLat, parsedLng, radiusKm);
    } catch (_e) {
      candidatePlaces = [];
    }
  }

  let prompt = '';
  if (hasGps && candidatePlaces.length > 0) {
    const candidatesText = candidatePlaces
      .map(
        (p, idx) =>
          `Quán ${idx + 1}: ${p.name} - Khoảng cách: ${p.distanceKm} km${p.address ? ` - Địa chỉ: ${p.address}` : ''}${p.cuisine ? ` - Thể loại: ${p.cuisine}` : ''} - Toạ độ: ${p.lat}, ${p.lng}`
      )
      .join('\n');

    prompt = `Bạn là chuyên gia tư vấn ẩm thực Việt Nam cho ứng dụng Dishcision.
Người dùng đang cần gợi ý quán ăn và món ăn ngon nhất quanh khu vực hiện tại với các tiêu chí:
- Vị trí GPS người dùng: ${parsedLat}, ${parsedLng}
- Bán kính tìm kiếm: ${radiusKm} km
- Sở thích món ăn: ${foodPreference || craving || 'Món ngon, chuẩn vị, hấp dẫn'}
- Tâm trạng hoặc yêu cầu thêm: ${mood || 'Tìm quán ngon gần đây'}
- Ngân sách: ${budget || 'Bình dân'}
- Số người cùng ăn: ${companions || 1}

Dưới đây là danh sách tối đa 20 quán ăn thực tế gần nhất trong bán kính do OpenStreetMap cung cấp:
${candidatesText}

HƯỚNG DẪN ĐÁNH GIÁ VÀ LỰA CHỌN:
1. Chọn ra 3 quán ăn xuất sắc nhất từ danh sách trên phù hợp với sở thích món ăn và ngân sách của người dùng.
2. Với mỗi quán, gợi ý 1 món ăn đặc trưng nên thử nhất kèm khoảng giá hợp lý.
3. Giải thích ngắn gọn lý do tại sao quán và món đó phù hợp dựa trên khẩu vị và khoảng cách.
4. Giữ nguyên chính xác toạ độ vĩ độ và kinh độ của quán để phục vụ tính năng mở Google Maps chỉ đường.
5. Đánh giá chất lượng quán: ưu tiên các quán có cự ly gần thuận tiện và uy tín.

YÊU CẦU: Trả về DUY NHẤT một mảng JSON gồm 3 đối tượng, không thêm bất kỳ văn bản nào khác ngoài JSON:
[
  {
    "dishName": "Tên món ăn gợi ý",
    "restaurantName": "Tên quán ăn chính xác trong danh sách",
    "address": "Địa chỉ quán hoặc khu vực",
    "distanceKm": 1.2,
    "rating": 4.5,
    "reason": "Lý do gợi ý ngắn gọn thuyết phục",
    "estimatedPrice": "45.000 - 65.000 VND",
    "lat": 10.7769,
    "lng": 106.7009
  }
]`;
  } else {
    prompt = `Bạn là chuyên gia tư vấn ẩm thực Việt Nam cho ứng dụng Dishcision.
Dựa trên các tiêu chí sau, hãy gợi ý 3 món ăn ngon nhất, chuẩn vị Việt Nam:
- Tâm trạng và cảm xúc: ${mood || 'Muốn ăn gì đó ngon miệng'}
- Sở thích món ăn: ${foodPreference || craving || 'Món ngon đậm đà'}
- Ngân sách: ${budget || 'Bình dân'}
- Số người cùng ăn: ${companions || 1}
- Nhu cầu đặc biệt: ${craving || 'Không có'}

YÊU CẦU: Trả về DUY NHẤT một mảng JSON gồm 3 đối tượng, không thêm bất kỳ văn bản nào khác ngoài JSON:
[
  {
    "dishName": "Tên món ăn tiếng Việt",
    "restaurantName": "Gợi ý loại quán ăn hoặc tên quán phổ biến",
    "reason": "Lý do gợi ý ngắn gọn, thu hút, đúng với tâm trạng",
    "estimatedPrice": "45.000 - 65.000 VND"
  }
]`;
  }

  const aiResult = await callGeminiAI(prompt);
  metrics = {
    promptTokens: aiResult.usageMetadata.promptTokenCount,
    completionTokens: aiResult.usageMetadata.candidatesTokenCount,
    totalTokens: aiResult.usageMetadata.totalTokenCount,
    latencyMs: aiResult.latencyMs,
    isFormatValid: aiResult.isFormatValid,
  };

  if (aiResult.suggestions && aiResult.suggestions.length > 0) {
    suggestions = aiResult.suggestions.slice(0, 3).map((item, idx) => {
      const pLat = typeof item.lat === 'number' ? item.lat : (parseFloat(String(item.lat)) || parsedLat);
      const pLng = typeof item.lng === 'number' ? item.lng : (parseFloat(String(item.lng)) || parsedLng);
      const matchedCandidate = candidatePlaces.find(
        (c) => c.name.toLowerCase() === (item.restaurantName || '').toLowerCase()
      );
      const finalLat = matchedCandidate ? matchedCandidate.lat : (hasGps ? pLat : undefined);
      const finalLng = matchedCandidate ? matchedCandidate.lng : (hasGps ? pLng : undefined);
      const finalDist = matchedCandidate
        ? matchedCandidate.distanceKm
        : (typeof item.distanceKm === 'number' ? item.distanceKm : (hasGps ? 1.0 : undefined));

      let mapsUrl = '';
      if (finalLat && finalLng) {
        mapsUrl = `https://www.google.com/maps/dir/?api=1&destination=${finalLat},${finalLng}&travelmode=driving`;
      } else {
        const queryTarget = item.restaurantName || item.dishName || 'quán ăn';
        mapsUrl = `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(queryTarget)}`;
      }

      return {
        rank: idx + 1,
        dishName: item.dishName || 'Món ngon gợi ý',
        restaurantName: item.restaurantName || (matchedCandidate ? matchedCandidate.name : 'Quán ăn gần bạn'),
        address: item.address || (matchedCandidate?.address) || 'Gần vị trí của bạn',
        distanceKm: finalDist,
        rating: typeof item.rating === 'number' ? item.rating : 4.5,
        reason: item.reason || '',
        estimatedPrice: item.estimatedPrice || 'Bình dân',
        lat: finalLat,
        lng: finalLng,
        mapsUrl,
      };
    });
  } else {
    modelUsed = 'database-matcher';
    const maxBudget = budget ? parseInt(String(budget).replace(/[^\d]/g, ''), 10) : 0;
    let dbDishes = await prisma.dish.findMany({
      include: { storeUser: { select: { fullName: true } } },
    });
    if (dbDishes.length === 0) {
      errorResponse(res, 'Dịch vụ gợi ý món ăn tạm thời chưa có dữ liệu', 503);
      return;
    }
    const filterKeyword = craving || foodPreference;
    if (filterKeyword) {
      const q = String(filterKeyword).toLowerCase();
      const matched = dbDishes.filter(
        (d) => d.name.toLowerCase().includes(q) || d.category.toLowerCase().includes(q) || d.description.toLowerCase().includes(q),
      );
      if (matched.length > 0) dbDishes = matched;
    }
    if (maxBudget > 0) {
      const affordable = dbDishes.filter((d) => d.price <= maxBudget);
      if (affordable.length > 0) dbDishes = affordable;
    }
    const shuffled = [...dbDishes].sort(() => Math.random() - 0.5).slice(0, 3);
    suggestions = shuffled.map((d, i) => ({
      rank: i + 1,
      dishName: d.name,
      restaurantName: d.storeUser.fullName,
      address: 'Quán ăn trong ứng dụng Dishcision',
      distanceKm: hasGps ? 1.0 : undefined,
      rating: 4.5,
      reason: `${d.description} - ${d.storeUser.fullName}`,
      estimatedPrice: d.formattedPrice,
      mapsUrl: `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(d.storeUser.fullName)}`,
    }));
  }

  let requestId: number | null = null;
  if (userId) {
    const aiRequest = await prisma.aIRequest.create({
      data: {
        userId,
        mood: mood || 'Tự động gợi ý',
        budget: String(budget || 'Bình dân'),
        companions: companions ? Number(companions) : 1,
        craving: craving || null,
        resultJson: {
          suggestions,
          metrics,
        },
        modelUsed,
      },
    });
    requestId = aiRequest.id;
    logActivity({
      userId,
      action: 'AI_FOOD_DECIDE',
      targetType: 'AIConfig' as any,
      targetId: requestId,
      details: `Yêu cầu Gemini AI gợi ý món ăn: ${craving || mood || 'Tự động'}`.slice(0, 150),
      ipAddress: req.ip,
    });
  }

  successResponse(res, {
    requestId,
    suggestions,
    modelUsed,
  });
}

// ── POST /ai/requests/:requestId/feedback ─

export async function submitFeedback(req: AuthRequest, res: Response): Promise<void> {
  const userId = req.user!.userId;
  const requestId = parsePositiveInt(req.params.requestId);
  if (!requestId) {
    errorResponse(res, 'Invalid AI request ID', 400);
    return;
  }
  const { rating, comment } = req.body;

  const aiRequest = await prisma.aIRequest.findFirst({ where: { id: requestId, userId } });
  if (!aiRequest) {
    errorResponse(res, 'AI request not found', 404);
    return;
  }

  await prisma.aIRequest.update({
    where: { id: requestId },
    data: { feedbackRating: rating, feedbackComment: comment },
  });

  logActivity({
    userId,
    action: 'SUBMIT_AI_FEEDBACK',
    targetType: 'AIConfig' as any,
    targetId: requestId,
    details: `Đánh giá gợi ý AI: ${rating} sao`,
    ipAddress: req.ip,
  });

  successResponse(res, null, 'Feedback recorded', 201);
}

import { Response } from 'express';
import { prisma } from '../config/prisma';
import { successResponse, errorResponse } from '../utils/response';
import { parsePositiveInt } from '../utils/http';
import { AuthRequest } from '../middlewares/auth.middleware';
import { logActivity } from '../utils/audit';
import { findNearbyPlaces } from '../utils/places';

interface GeminiCallResult {
  suggestions: any[] | null;
  usageMetadata: {
    promptTokenCount: number;
    candidatesTokenCount: number;
    totalTokenCount: number;
  };
  latencyMs: number;
  isFormatValid: boolean;
  modelName?: string;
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

export function calculateBayesianRating(r: number, v: number, m: number = 10, c: number = 4.0): number {
  if (!v || v <= 0) return Math.min(Math.max(r, 1.0), 5.0);
  const wr = (v / (v + m)) * r + (m / (v + m)) * c;
  return Math.round(wr * 10) / 10;
}

export async function fetchNearbyRestaurantsOSM(
  lat: number,
  lon: number,
  radiusKm: number = 3,
  keyword?: string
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
    const ql = `[out:json][timeout:5];(node["amenity"~"restaurant|fast_food|cafe"](${bottom.toFixed(5)},${left.toFixed(5)},${top.toFixed(5)},${right.toFixed(5)}););out 40;`;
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

  // 2. Nếu có keyword món ăn hoặc quán dưới 10 thì tìm thêm theo từ khóa trên Nominatim OpenStreetMap
  const cleanKeyword = keyword?.trim();
  if (cleanKeyword || places.length < 5) {
    try {
      const viewbox = `${left.toFixed(5)},${top.toFixed(5)},${right.toFixed(5)},${bottom.toFixed(5)}`;
      const queryStr = cleanKeyword ? encodeURIComponent(cleanKeyword) : 'nh%C3%A0+h%C3%A0ng';
      const url = `https://nominatim.openstreetmap.org/search?format=json&q=${queryStr}&viewbox=${viewbox}&bounded=1&limit=25`;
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

  // Ưu tiên các quán có tên hoặc thể loại chứa từ khóa món ăn
  if (cleanKeyword) {
    const qLower = cleanKeyword.toLowerCase();
    places.sort((a, b) => {
      const aMatch = a.name.toLowerCase().includes(qLower) || (a.cuisine && a.cuisine.toLowerCase().includes(qLower));
      const bMatch = b.name.toLowerCase().includes(qLower) || (b.cuisine && b.cuisine.toLowerCase().includes(qLower));
      if (aMatch && !bMatch) return -1;
      if (!aMatch && bMatch) return 1;
      return a.distanceKm - b.distanceKm;
    });
  } else {
    places.sort((a, b) => a.distanceKm - b.distanceKm);
  }

  return places.slice(0, 20);
}

async function reverseGeocodeArea(lat: number, lon: number): Promise<string> {
  try {
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), 2500);
    const url = `https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=${lat}&lon=${lon}&accept-language=vi`;
    const resp = await fetch(url, {
      headers: { 'User-Agent': 'DishcisionApp/1.0 (contact@dishcision.com)' },
      signal: controller.signal,
    });
    clearTimeout(timeoutId);
    if (!resp.ok) return '';
    const data: any = await resp.json();
    const addr = data?.address || {};
    const parts = [
      addr.road,
      addr.suburb || addr.quarter || addr.village || addr.town,
      addr.city_district || addr.district || addr.county,
      addr.city || addr.state,
    ].filter(Boolean);
    return parts.join(', ');
  } catch {
    return '';
  }
}

function sanitizeNoParentheses(val: any): string {
  if (val === null || val === undefined) return '';
  return String(val).replace(/[()]/g, '').trim();
}

function extractSuggestionsFromText(rawText: string): any[] | null {
  if (!rawText) return null;

  const tryParseArray = (candidate: string): any[] | null => {
    try {
      const parsed = JSON.parse(candidate);
      if (Array.isArray(parsed) && parsed.length > 0 && parsed[0]?.dishName) {
        return parsed;
      }
    } catch {
      return null;
    }
    return null;
  };

  // 1. Ưu tiên bóc nội dung trong khối markdown ```json ... ```
  const fenceMatches = rawText.matchAll(/```(?:json)?\s*([\s\S]*?)```/gi);
  for (const m of fenceMatches) {
    const inner = m[1].trim();
    const res = tryParseArray(inner);
    if (res) return res;
  }

  // 2. Quét từng mảng JSON cân bằng ngoặc [...] để tránh bị dính trích dẫn [1], [2] từ Google Search
  let inString = false;
  let escapeNext = false;
  let depth = 0;
  let startIdx = -1;

  for (let i = 0; i < rawText.length; i++) {
    const ch = rawText[i];
    if (escapeNext) {
      escapeNext = false;
      continue;
    }
    if (ch === '\\' && inString) {
      escapeNext = true;
      continue;
    }
    if (ch === '"') {
      inString = !inString;
      continue;
    }
    if (inString) continue;

    if (ch === '[') {
      if (depth === 0) startIdx = i;
      depth++;
    } else if (ch === ']') {
      if (depth > 0) {
        depth--;
        if (depth === 0 && startIdx !== -1) {
          const slice = rawText.slice(startIdx, i + 1);
          const res = tryParseArray(slice);
          if (res) return res;
          startIdx = -1;
        }
      }
    }
  }

  return null;
}

async function callGeminiAI(prompt: string, useSearchGrounding: boolean = false): Promise<GeminiCallResult> {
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

  const requestBody: any = {
    contents: [{ parts: [{ text: prompt }] }],
    generationConfig: {
      temperature: 0.3,
    },
  };

  if (useSearchGrounding) {
    requestBody.tools = [{ google_search: {} }];
  } else {
    requestBody.generationConfig.responseMimeType = 'application/json';
  }

  const fallbackModels = ['gemini-2.5-flash', 'gemini-2.5-flash-lite', 'gemini-flash-latest'];
  let lastData: any = null;
  let lastRawText = '';
  let parsedSuggestions: any[] | null = null;
  let succeededModel: string | undefined;

  for (const model of fallbackModels) {
    const url = `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${apiKey}`;
    const maxAttempts = 2;

    for (let attempt = 1; attempt <= maxAttempts; attempt++) {
      try {
        const response = await fetch(url, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(requestBody),
        });

        if (!response.ok) {
          console.error(`[AI] Gemini ${model} error, attempt ${attempt}/${maxAttempts}: ${response.status} ${response.statusText}`);
          if (response.status === 429 || response.status === 404) {
            break;
          }
          if (attempt < maxAttempts && response.status === 503) {
            await new Promise((resolve) => setTimeout(resolve, 1000));
            continue;
          }
          break;
        }

        const data: any = await response.json();
        const parts = data?.candidates?.[0]?.content?.parts;
        const combinedText = Array.isArray(parts)
          ? parts.map((p: any) => p?.text || '').filter(Boolean).join('\n')
          : '';

        lastData = data;
        lastRawText = combinedText;

        const extracted = extractSuggestionsFromText(combinedText);
        if (extracted) {
          parsedSuggestions = extracted;
          succeededModel = model;
          break;
        }

        console.error(`[AI] Gemini ${model} returned non-JSON or empty suggestions, raw length=${combinedText.length}`);
        break;
      } catch (fetchError) {
        console.error(`[AI] Call to Gemini ${model} failed, attempt ${attempt}/${maxAttempts}:`, fetchError);
        if (attempt < maxAttempts) {
          await new Promise((resolve) => setTimeout(resolve, 1000));
          continue;
        }
      }
    }

    if (parsedSuggestions) {
      break;
    }
  }

  const promptTokens = lastData?.usageMetadata?.promptTokenCount ?? Math.round(prompt.length / 3.5);
  const completionTokens = lastData?.usageMetadata?.candidatesTokenCount ?? Math.round(lastRawText.length / 3.5);
  const totalTokens = lastData?.usageMetadata?.totalTokenCount ?? (promptTokens + completionTokens);

  const usageMetadata = {
    promptTokenCount: promptTokens,
    candidatesTokenCount: completionTokens,
    totalTokenCount: totalTokens,
  };

  return {
    suggestions: parsedSuggestions,
    usageMetadata,
    latencyMs: Date.now() - startTime,
    isFormatValid: Boolean(parsedSuggestions),
    modelName: succeededModel,
  };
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

  const rawLat = userLat ?? (req.body as any).lat;
  const rawLng = userLng ?? (req.body as any).userLon ?? (req.body as any).lon ?? (req.body as any).lng;
  const parsedLat = typeof rawLat === 'number' ? rawLat : parseFloat(String(rawLat || ''));
  const parsedLng = typeof rawLng === 'number' ? rawLng : parseFloat(String(rawLng || ''));
  const rawDist = maxDistanceKm ?? (req.body as any).radiusKm ?? (req.body as any).distanceKm;
  const radiusKm = typeof rawDist === 'number' ? rawDist : (parseFloat(String(rawDist || '')) || 3);
  const hasGps = !isNaN(parsedLat) && !isNaN(parsedLng) && parsedLat !== 0 && parsedLng !== 0;

  const targetDish = (foodPreference || craving || 'Món ngon đậm đà').trim();

  let candidatePlaces: NearbyPlace[] = [];
  let areaName = '';
  if (hasGps) {
    const [osmResult, geoResult] = await Promise.all([
      fetchNearbyRestaurantsOSM(parsedLat, parsedLng, radiusKm, targetDish).catch(() => []),
      reverseGeocodeArea(parsedLat, parsedLng),
    ]);
    candidatePlaces = osmResult;
    areaName = geoResult;
  }

  let prompt = '';
  if (hasGps) {
    const candidatesSection = candidatePlaces.length > 0
      ? `Dưới đây là danh sách các quán ăn quanh khu vực do bản đồ OpenStreetMap cung cấp:\n${candidatePlaces
          .map(
            (p, idx) =>
              `Quán ${idx + 1}: ${p.name} - Khoảng cách: ${p.distanceKm} km${p.address ? ` - Địa chỉ: ${p.address}` : ''}${p.cuisine ? ` - Thể loại: ${p.cuisine}` : ''} - Toạ độ: ${p.lat}, ${p.lng}`
          )
          .join('\n')}`
      : 'Bản đồ OpenStreetMap chưa có danh sách quán sẵn tại toạ độ này, hãy dùng trực tiếp Google Search để tìm quán thực tế.';

    prompt = `Bạn là chuyên gia tư vấn ẩm thực Việt Nam cho ứng dụng Dishcision.
Người dùng đang ở khu vực: ${areaName || 'Gần toạ độ GPS bên dưới'}
Toạ độ GPS hiện tại: ${parsedLat}, ${parsedLng}
Bán kính tìm kiếm: ${radiusKm} km quanh vị trí hiện tại.
Món ăn người dùng yêu cầu: "${targetDish}"
Tâm trạng hoặc ghi chú thêm: ${mood || craving || 'Tìm quán ngon gần đây'}
Ngân sách: ${budget || 'Bình dân'}
Số người cùng ăn: ${companions || 1}

${candidatesSection}

YÊU CẦU BẮT BUỘC VÀ QUY TẮC KIỂM TRA THỰC ĐƠN THỰC TẾ:
1. SỬ DỤNG CÔNG CỤ GOOGLE SEARCH để tra cứu thực tế quán ăn bán món "${targetDish}" tại khu vực "${areaName || `${parsedLat}, ${parsedLng}`}" trong bán kính ${radiusKm} km.
2. XÁC MINH CHẮC CHẮN 100%: Chỉ chọn những quán CÓ TÊN RIÊNG CỤ THỂ, CÓ THẬT ngoài đời và kết quả tìm kiếm XÁC MINH RÕ RÀNG có bán món "${targetDish}".
3. TUYỆT ĐỐI CẤM TRẢ VỀ TÊN QUÁN CHUNG CHUNG như "Quán bún chả bình dân", "Quán ăn vặt", "Quán cơm gần đây" hoặc quán cà phê, quán nước không bán món yêu cầu. Phải là TÊN QUÁN THẬT kèm ĐỊA CHỈ THẬT có số nhà, tên đường, phường, quận.
4. Nếu các quán trong danh sách bản đồ trên không bán món "${targetDish}", hãy dùng Google Search tìm 3 quán thật nổi tiếng hoặc được đánh giá tốt nhất gần khu vực "${areaName || `${parsedLat}, ${parsedLng}`}" đang bán đúng món "${targetDish}".
5. THÔNG TIN THỰC TẾ BẮT BUỘC TRÍCH XUẤT:
   - dishName: Tên món ăn chính xác có trên thực đơn
   - restaurantName: Tên riêng chính xác của quán ăn có thật
   - address: Địa chỉ đầy đủ số nhà, tên đường, phường, quận của quán
   - distanceKm: Khoảng cách cự ly tính bằng km
   - rating: Điểm số sao đánh giá thật trên internet, ví dụ 4.2 hoặc 4.5
   - reviewCount: Tổng số lượng bài đánh giá thật của khách, ví dụ 150 hoặc 350
   - sampleReview: Trích dẫn 1 câu nhận xét thật tiêu biểu của khách hàng về món ăn tại quán
   - estimatedPrice: Giá tiền thực tế của món ăn trên thực đơn, ví dụ 45.000 - 65.000 VND
   - reason: Nhận xét ngắn gọn vì sao quán này ngon dựa trên đánh giá thực tế của thực khách
   - lat: Vĩ độ của quán
   - lng: Kinh độ của quán
6. QUY TẮC BẮT BUỘC VỀ VĂN BẢN: TUYỆT ĐỐI KHÔNG SỬ DỤNG DẤU NGOẶC ĐƠN TRONG BẤT KỲ TRƯỜNG DỮ LIỆU NÀO TRẢ VỀ. Không dùng ngoặc đơn để chú thích hoặc ghi ví dụ.

YÊU CẦU ĐỊNH DẠNG: Trả về DUY NHẤT một khối mã JSON \`\`\`json [ ... ] \`\`\` gồm tối đa 3 quán xuất sắc nhất, không thêm bất kỳ văn bản nào ngoài khối JSON:
\`\`\`json
[
  {
    "dishName": "Tên món ăn cụ thể trên menu",
    "restaurantName": "Tên riêng chính xác của quán ăn",
    "address": "Số nhà, tên đường, phường, quận",
    "distanceKm": 1.2,
    "rating": 4.3,
    "reviewCount": 350,
    "sampleReview": "Trích dẫn 1 câu nhận xét thật của khách",
    "estimatedPrice": "65.000 VND",
    "reason": "Lý do vì sao quán này ngon dựa trên đánh giá thực tế",
    "lat": 10.7769,
    "lng": 106.7009
  }
]
\`\`\``;
  } else {
    prompt = `Bạn là chuyên gia tư vấn ẩm thực Việt Nam cho ứng dụng Dishcision.
Người dùng đang cần gợi ý 3 món ăn ngon chuẩn vị Việt Nam:
- Tâm trạng và cảm xúc: ${mood || 'Muốn ăn gì đó ngon miệng'}
- Sở thích món ăn: ${targetDish}
- Ngân sách: ${budget || 'Bình dân'}
- Số người cùng ăn: ${companions || 1}
- Nhu cầu đặc biệt: ${craving || 'Không có'}

QUY TẮC BẮT BUỘC VỀ VĂN BẢN: TUYỆT ĐỐI KHÔNG SỬ DỤNG DẤU NGOẶC ĐƠN TRONG BẤT KỲ TRƯỜNG DỮ LIỆU NÀO TRẢ VỀ.

YÊU CẦU ĐỊNH DẠNG: Trả về DUY NHẤT một khối mã JSON \`\`\`json [ ... ] \`\`\` gồm 3 món ăn:
\`\`\`json
[
  {
    "dishName": "Tên món ăn tiếng Việt",
    "restaurantName": "Gợi ý loại quán ăn hoặc tên quán phổ biến",
    "reason": "Lý do gợi ý ngắn gọn thu hút đúng với tâm trạng",
    "estimatedPrice": "45.000 - 65.000 VND",
    "rating": 4.5,
    "reviewCount": 100
  }
]
\`\`\``;
  }

  const aiResult = await callGeminiAI(prompt, hasGps);
  metrics = {
    promptTokens: aiResult.usageMetadata.promptTokenCount,
    completionTokens: aiResult.usageMetadata.candidatesTokenCount,
    totalTokens: aiResult.usageMetadata.totalTokenCount,
    latencyMs: aiResult.latencyMs,
    isFormatValid: aiResult.isFormatValid,
  };

  if (aiResult.suggestions && aiResult.suggestions.length > 0) {
    modelUsed = aiResult.modelName || 'gemini-2.5-flash';
    suggestions = aiResult.suggestions.slice(0, 3).map((item, idx) => {
      const matchedCandidate = candidatePlaces.find(
        (c) => c.name.toLowerCase() === (item.restaurantName || '').toLowerCase()
      );
      const finalLat = matchedCandidate ? matchedCandidate.lat : undefined;
      const finalLng = matchedCandidate ? matchedCandidate.lng : undefined;
      const finalDist = matchedCandidate
        ? matchedCandidate.distanceKm
        : (typeof item.distanceKm === 'number' ? item.distanceKm : (hasGps ? 1.0 : undefined));

      const rawRating = typeof item.rating === 'number' ? item.rating : 4.5;
      const count = typeof item.reviewCount === 'number' ? item.reviewCount : (typeof item.reviewsCount === 'number' ? item.reviewsCount : 0);
      const bayesianRating = calculateBayesianRating(rawRating, count);

      const cleanRestaurant = sanitizeNoParentheses(item.restaurantName || (matchedCandidate ? matchedCandidate.name : 'Quán ăn gần bạn'));
      const rawAddress = sanitizeNoParentheses(item.address || matchedCandidate?.address || '');
      const hasSpecificAddress = Boolean(rawAddress) && !rawAddress.toLowerCase().includes('gần vị trí của bạn');

      let mapsUrl = '';
      if (hasSpecificAddress && cleanRestaurant && !cleanRestaurant.toLowerCase().includes('quán ăn gần bạn')) {
        const destQuery = rawAddress.toLowerCase().includes(cleanRestaurant.toLowerCase())
          ? rawAddress
          : `${cleanRestaurant}, ${rawAddress}`;
        mapsUrl = `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(destQuery)}&travelmode=driving`;
      } else if (finalLat && finalLng) {
        mapsUrl = `https://www.google.com/maps/dir/?api=1&destination=${finalLat},${finalLng}&travelmode=driving`;
      } else {
        const queryTarget = cleanRestaurant || sanitizeNoParentheses(item.dishName) || 'quán ăn';
        mapsUrl = `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(queryTarget)}`;
      }

      return {
        rank: idx + 1,
        dishName: sanitizeNoParentheses(item.dishName || 'Món ngon gợi ý'),
        restaurantName: cleanRestaurant,
        address: rawAddress || 'Gần vị trí của bạn',
        distanceKm: finalDist,
        rating: bayesianRating,
        reviewCount: count > 0 ? count : undefined,
        sampleReview: item.sampleReview ? sanitizeNoParentheses(item.sampleReview) : undefined,
        reason: sanitizeNoParentheses(item.reason || ''),
        estimatedPrice: sanitizeNoParentheses(item.estimatedPrice || 'Bình dân'),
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
      dishName: sanitizeNoParentheses(d.name),
      restaurantName: sanitizeNoParentheses(d.storeUser.fullName),
      address: 'Quán ăn trong ứng dụng Dishcision',
      distanceKm: hasGps ? 1.0 : undefined,
      rating: 4.5,
      reason: sanitizeNoParentheses(`${d.description} - ${d.storeUser.fullName}`),
      estimatedPrice: sanitizeNoParentheses(d.formattedPrice),
      mapsUrl: `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(d.storeUser.fullName)}`,
    }));
  }

  // Vị trí chỉ dùng để tìm quán lúc này, không lưu vào DB
  const { lat, lng } = req.body;
  const origin =
    lat != null && lng != null && Math.abs(Number(lat)) <= 90 && Math.abs(Number(lng)) <= 180
      ? { lat: Number(lat), lng: Number(lng) }
      : null;
  if (origin && suggestions) {
    suggestions = await Promise.all(
      suggestions.map(async (s) => ({ ...s, places: await findNearbyPlaces(s.dishName, origin) })),
    );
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

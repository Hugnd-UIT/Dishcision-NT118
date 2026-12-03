import { Request, Response } from 'express';
import { prisma } from '../config/prisma';
import { getCache, setCache, CACHE_TTL } from '../config/redis';
import { successResponse, paginatedResponse } from '../utils/response';
import { parsePagination } from '../utils/http';
import { AuthRequest } from '../middlewares/auth.middleware';
import { formatUser, resolveAvatarUrl } from './user.controller';
import { buildPostAuthorWhere, getBlockedUserIds } from '../utils/privacy';

const AUTHOR_SELECT = {
  id: true, username: true, fullName: true, avatarUrl: true,
  bio: true, city: true, role: true, isVerified: true,
  _count: {
    select: {
      followers: true,
      following: true,
      posts: { where: { status: 'Active' as const } },
    },
  },
};

function formatPost(post: any) {
  const { id, _count, author, ...rest } = post;
  return {
    postId: id,
    author: author ? formatUser(author) : undefined,
    ...rest,
    likesCount: _count?.likes ?? 0,
    commentsCount: _count?.comments ?? 0,
    sharesCount: _count?.shares ?? 0,
  };
}

// ── GET /search/food ──────────────────────

export async function searchFood(req: AuthRequest, res: Response): Promise<void> {
  const { keyword, location } = req.query;
  const { page: p, limit: l, skip } = parsePagination(req.query, 10, 100);
  const viewerId = req.user?.userId;
  const blockedIds = await getBlockedUserIds(viewerId);

  const where: any = {
    status: 'Active',
    author: buildPostAuthorWhere(viewerId, blockedIds),
  };
  if (keyword) {
    const kw = String(keyword).trim();
    where.OR = [
      { content: { contains: kw, mode: 'insensitive' } },
      { hashtags: { has: kw } },
    ];
  }
  if (location) where.locationUrl = { contains: location as string, mode: 'insensitive' };

  const [posts, total] = await Promise.all([
    prisma.post.findMany({
      where,
      include: {
        author: { select: AUTHOR_SELECT },
        images: true,
        _count: {
          select: {
            likes: true,
            comments: { where: { author: { accountStatus: 'Active' as const } } },
            shares: true,
          },
        },
      },
      orderBy: { createdAt: 'desc' },
      skip, take: l,
    }),
    prisma.post.count({ where }),
  ]);

  paginatedResponse(res, posts.map(formatPost), { page: p, limit: l, total });
}

// ── GET /search/accounts ──────────────────

export async function searchAccounts(req: AuthRequest, res: Response): Promise<void> {
  const { keyword } = req.query;
  const { page: p, limit: l, skip } = parsePagination(req.query, 10, 100);
  const blockedIds = await getBlockedUserIds(req.user?.userId);

  const where: any = {
    accountStatus: 'Active',
    ...(blockedIds.length > 0 ? { id: { notIn: blockedIds } } : {}),
  };
  if (keyword) {
    const kw = String(keyword).trim();
    where.OR = [
      { username: { contains: kw, mode: 'insensitive' } },
      { fullName: { contains: kw, mode: 'insensitive' } },
    ];
  }

  const [users, total] = await Promise.all([
    prisma.user.findMany({
      where,
      select: AUTHOR_SELECT,
      skip, take: l,
    }),
    prisma.user.count({ where }),
  ]);

  paginatedResponse(res, users.map(formatUser), { page: p, limit: l, total });
}

// ── GET /search/dishes ────────────────────

export async function searchDishes(req: Request, res: Response): Promise<void> {
  const keyword = typeof req.query.keyword === 'string' ? req.query.keyword.trim() : '';
  const { page: p, limit: l, skip } = parsePagination(req.query, 20, 100);

  const where: any = { storeUser: { accountStatus: 'Active' } };
  if (keyword) {
    where.OR = [
      { name: { contains: keyword, mode: 'insensitive' } },
      { category: { contains: keyword, mode: 'insensitive' } },
      { description: { contains: keyword, mode: 'insensitive' } },
      { storeUser: { fullName: { contains: keyword, mode: 'insensitive' } } },
    ];
  }

  const [dishes, total] = await Promise.all([
    prisma.dish.findMany({
      where,
      include: {
        storeUser: {
          select: { id: true, fullName: true, storeProfile: { select: { address: true } } },
        },
      },
      orderBy: [{ rating: 'desc' }, { reviewsCount: 'desc' }],
      skip,
      take: l,
    }),
    prisma.dish.count({ where }),
  ]);

  const formatted = dishes.map((d) => ({
    id: d.id,
    name: d.name,
    price: d.price,
    formattedPrice: d.formattedPrice,
    description: d.description,
    imageUrl: d.imageUrl,
    category: d.category,
    rating: d.rating,
    reviewsCount: d.reviewsCount,
    storeId: d.storeUserId,
    storeName: d.storeUser.fullName,
    storeAddress: d.storeUser.storeProfile?.address || '',
  }));

  paginatedResponse(res, formatted, { page: p, limit: l, total });
}

// ── GET /search/stores ────────────────────

export async function searchStores(req: Request, res: Response): Promise<void> {
  const keyword = typeof req.query.keyword === 'string' ? req.query.keyword.trim() : '';
  const { page: p, limit: l, skip } = parsePagination(req.query, 20, 100);

  const where: any = { role: 'RestaurantAccount', accountStatus: 'Active' };
  if (keyword) {
    where.OR = [
      { fullName: { contains: keyword, mode: 'insensitive' } },
      { bio: { contains: keyword, mode: 'insensitive' } },
      { storeProfile: { address: { contains: keyword, mode: 'insensitive' } } },
      { dishes: { some: { name: { contains: keyword, mode: 'insensitive' } } } },
    ];
  }

  const [stores, total] = await Promise.all([
    prisma.user.findMany({
      where,
      include: {
        storeProfile: true,
        dishes: { take: 3, orderBy: { rating: 'desc' } },
        _count: { select: { followers: true } },
      },
      skip,
      take: l,
    }),
    prisma.user.count({ where }),
  ]);

  const formatted = stores.map((s) => ({
    id: s.id,
    name: s.fullName,
    username: s.username,
    avatarUrl: resolveAvatarUrl(s.avatarUrl),
    bio: s.bio || '',
    address: s.storeProfile?.address || '',
    openHours: s.storeProfile?.openHours || '',
    isOpen: s.storeProfile?.isOpen ?? true,
    rating: s.storeProfile?.rating ?? 0,
    highlightDish: s.storeProfile?.highlightDish || s.dishes[0]?.name || '',
    dishPrice: s.storeProfile?.dishPrice || s.dishes[0]?.formattedPrice || '',
    followersCount: s._count.followers,
  }));

  paginatedResponse(res, formatted, { page: p, limit: l, total });
}

// ── GET /search/trending ──────────────────

export async function getTrending(_req: Request, res: Response): Promise<void> {
  const cacheKey = 'search:trending';
  const cached = await getCache(cacheKey);
  if (cached) { successResponse(res, cached); return; }

  const [posts, topDishes] = await Promise.all([
    prisma.post.findMany({
      where: {
        status: 'Active',
        author: { accountStatus: 'Active' },
        createdAt: { gte: new Date(Date.now() - 30 * 24 * 60 * 60 * 1000) },
      },
      select: {
        hashtags: true,
        _count: { select: { likes: true, comments: true } },
      },
    }),
    prisma.dish.findMany({
      where: { storeUser: { accountStatus: 'Active' } },
      take: 40,
      select: { id: true, name: true, category: true, rating: true, reviewsCount: true },
    }),
  ]);

  const tagScore: Record<string, number> = {};
  posts.forEach((p) => {
    const likes = p._count?.likes || 0;
    const comments = p._count?.comments || 0;
    const engagementWeight = 1 + likes * 0.5 + comments * 1.0;
    p.hashtags.forEach((tag) => {
      tagScore[tag] = (tagScore[tag] || 0) + engagementWeight;
    });
  });

  const trendingHashtags = Object.entries(tagScore)
    .sort(([, a], [, b]) => b - a)
    .slice(0, 10)
    .map(([tag, postCount]) => ({ tag, postCount: Math.round(postCount) }));

  const trendingDishes = topDishes
    .map((d) => ({
      name: d.name,
      score: (d.rating || 0) * 2 + Math.log1p(d.reviewsCount || 0) * 3,
    }))
    .sort((a, b) => b.score - a.score)
    .slice(0, 10)
    .map((d) => d.name);

  const result = { trendingHashtags, trendingDishes };
  await setCache(cacheKey, result, CACHE_TTL.TRENDING);
  successResponse(res, result);
}

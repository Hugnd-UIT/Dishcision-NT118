import { Response } from 'express';
import { prisma } from '../config/prisma';
import { successResponse, paginatedResponse, errorResponse } from '../utils/response';
import { AuthRequest } from '../middlewares/auth.middleware';
import { formatUser } from './user.controller';
import { toRelativeUploadPath } from './upload.controller';
import { getBlockedUserIds } from '../utils/privacy';
import { logActivity } from '../utils/audit';

function formatReview(review: any) {
  const { id, author, ...rest } = review;
  return {
    reviewId: id,
    author: author ? formatUser(author) : undefined,
    ...rest,
  };
}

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

// ── GET /reviews ──────────────────────────

export async function getReviews(req: AuthRequest, res: Response): Promise<void> {
  const { restaurantName, rating, authorId, page = '1', limit = '10' } = req.query;
  const p = parseInt(page as string);
  const l = parseInt(limit as string);
  const skip = (p - 1) * l;
  const blockedIds = await getBlockedUserIds(req.user?.userId);

  const where: any = {
    author: {
      accountStatus: 'Active',
      ...(blockedIds.length > 0 ? { id: { notIn: blockedIds } } : {}),
    },
  };
  if (restaurantName) where.restaurantName = { contains: restaurantName as string, mode: 'insensitive' };
  if (rating) where.rating = parseInt(rating as string);
  if (authorId) {
    const aid = parseInt(authorId as string);
    if (!isNaN(aid)) where.authorId = aid;
  }

  const [reviews, total] = await Promise.all([
    prisma.review.findMany({
      where,
      include: { author: { select: AUTHOR_SELECT }, images: true },
      orderBy: { createdAt: 'desc' },
      skip, take: l,
    }),
    prisma.review.count({ where }),
  ]);

  paginatedResponse(res, reviews.map(formatReview), { page: p, limit: l, total });
}

// ── POST /reviews ─────────────────────────

export async function createReview(req: AuthRequest, res: Response): Promise<void> {
  const userId = req.user!.userId;
  const { restaurantName, locationUrl, rating, content, images, tags } = req.body;

  // Chủ quán không được tự đánh giá quán của mình
  const author = await prisma.user.findUnique({ where: { id: userId }, select: { role: true, fullName: true } });
  if (author?.role === 'RestaurantAccount' && restaurantName
      && author.fullName.trim().toLowerCase() === String(restaurantName).trim().toLowerCase()) {
    errorResponse(res, 'Chủ quán không thể tự đánh giá quán của mình', 403);
    return;
  }

  const review = await prisma.review.create({
    data: {
      authorId: userId,
      restaurantName,
      locationUrl,
      rating,
      content,
      tags: tags || [],
      images: images
        ? {
            create: images.map((img: any) => ({
              imageUrl: toRelativeUploadPath(img.imageUrl) || img.imageUrl,
              displayOrder: img.displayOrder ?? 0,
            })),
          }
        : undefined,
    },
    include: { author: { select: AUTHOR_SELECT }, images: true },
  });

  logActivity({
    userId,
    action: 'CREATE_REVIEW',
    targetType: 'Comment' as any,
    targetId: review.id,
    details: `Đánh giá ${rating} sao cho ${restaurantName || 'quán ăn'}`,
    ipAddress: req.ip,
  });

  successResponse(res, formatReview(review), 'Review posted', 201);
}

// ── DELETE /reviews/:reviewId ─────────────

export async function deleteReview(req: AuthRequest, res: Response): Promise<void> {
  const userId = req.user!.userId;
  const reviewId = parseInt(req.params.reviewId);

  const review = await prisma.review.findUnique({ where: { id: reviewId } });
  if (!review) { errorResponse(res, 'Review not found', 404); return; }
  if (review.authorId !== userId && req.user!.role !== 'Admin') {
    errorResponse(res, 'Not authorized', 403); return;
  }

  await prisma.review.delete({ where: { id: reviewId } });
  successResponse(res, null, 'Review deleted');
}

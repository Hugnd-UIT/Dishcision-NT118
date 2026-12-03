import { Router } from 'express';
import {
  getDashboardStats,
  listUsers,
  createUserAdmin,
  updateUserAdmin,
  deleteUserAdmin,
  updateUserStatus,
  warnUser,
  listPosts,
  pinPost,
  hidePost,
  deletePostAdmin,
  listReports,
  processReport,
  listAIConfigs,
  setActiveAIConfig,
  listAIPrompts,
  updateAIPrompt,
  getAIStats,
  broadcastSystemNotification,
  getAuditLogs,
  getActiveAccounts,
  verifyUser,
  listSupportTickets,
  replySupportTicket,
} from '../controllers/admin.controller';
import { authenticate, authorizeAdmin } from '../middlewares/auth.middleware';
import {
  validate,
  updateUserStatusSchema,
  warnUserSchema,
  processReportSchema,
  systemNotificationSchema,
} from '../middlewares/validate.middleware';

const router = Router();

// Dashboard Stats (overview)
router.get('/dashboard-stats', getDashboardStats);

// Post Management (accessible from web-admin)
router.get('/posts', listPosts);
router.patch('/posts/:postId/pin', pinPost);
router.patch('/posts/:postId/hide', hidePost);
router.delete('/posts/:postId', deletePostAdmin);

// User Management (accessible from web-admin)
router.get('/users', listUsers);
router.post('/users', createUserAdmin);
router.put('/users/:userId', updateUserAdmin);
router.delete('/users/:userId', deleteUserAdmin);
router.patch('/users/:userId/status', updateUserStatus);
router.post('/users/:userId/verify', verifyUser);

// AI Management (accessible from web-admin)
router.get('/ai-stats', getAIStats);
router.get('/ai-configs', listAIConfigs);
router.get('/ai-prompts', listAIPrompts);

// Audit Logs & Active Accounts (accessible from web-admin)
router.get('/audit-logs', getAuditLogs);
router.get('/active-accounts', getActiveAccounts);

// Support Tickets Management (accessible from web-admin)
router.get('/support-tickets', listSupportTickets);
router.post('/support-tickets/:ticketId/reply', replySupportTicket);

// Protect all other admin routes
router.use(authenticate, authorizeAdmin);

router.post('/users/:userId/warn', validate(warnUserSchema), warnUser);

// Reports Management
router.get('/reports', listReports);
router.patch('/reports/:reportId/process', validate(processReportSchema), processReport);

// AI Mutation Management
router.put('/ai-configs/:configId/active', setActiveAIConfig);
router.put('/ai-prompts/:promptId', updateAIPrompt);

// System Notifications & Audit Logs
router.post('/system-notifications', validate(systemNotificationSchema), broadcastSystemNotification);
router.get('/audit-logs', getAuditLogs);

export default router;

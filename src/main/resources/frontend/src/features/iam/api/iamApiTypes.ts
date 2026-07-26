export type IamUserStatus = 'ACTIVE' | 'DISABLED' | 'LOCKED';
export type PermissionRisk = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type PermissionAudience = 'HUMAN' | 'SERVICE' | 'INTERNAL';
export type PermissionGrantPolicy = 'BASELINE' | 'ASSIGNABLE' | 'ADMIN_ONLY' | 'SERVICE_ONLY' | 'INTERNAL_ONLY';
export type PermissionSourceKind = 'ROLE' | 'DIRECT' | 'DEPENDENCY' | 'ADMIN_WILDCARD';

export interface IamUserSummary {
  id: string;
  username: string;
  displayName: string;
  email?: string | null;
  status: IamUserStatus;
  mustChangePassword: boolean;
  roles: string[];
  directPermissionCount: number;
  effectivePermissionCount: number;
  lastLoginAt?: string | null;
  lastActivityAt?: string | null;
  version: number;
}

export interface IamUserPage {
  items: IamUserSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface IamRoleRef {
  id: string;
  code: string;
  name: string;
  source: 'SYSTEM' | 'CUSTOM';
}

export interface IamPermissionSource {
  source: PermissionSourceKind;
  sourceId?: string | null;
  sourceCode?: string | null;
}

export interface IamEffectivePermission {
  code: string;
  sources: IamPermissionSource[];
}

export interface IamUserDetail {
  id: string;
  username: string;
  displayName: string;
  email?: string | null;
  status: IamUserStatus;
  mustChangePassword: boolean;
  roles: IamRoleRef[];
  directPermissions: string[];
  effectivePermissions: IamEffectivePermission[];
  lastLoginAt?: string | null;
  lastActivityAt?: string | null;
  version: number;
}

export interface IamRoleSummary {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  system: boolean;
  defaultRole: boolean;
  editable: boolean;
  archived: boolean;
  permissions: string[];
  userCount: number;
  securityVersion: number;
  version: number;
}

export interface IamPermissionItem {
  id: string;
  code: string;
  category: string;
  name: string;
  description?: string | null;
  riskLevel: PermissionRisk;
  audience: PermissionAudience;
  grantPolicy: PermissionGrantPolicy;
  directGrantAllowed: boolean;
  displayOrder: number;
  enabled: boolean;
  dependencies: string[];
}

export interface CreatedIamUser {
  user: IamUserDetail;
  temporaryPassword: string;
  expiresAt: string;
}

export interface TemporaryPasswordResult {
  temporaryPassword: string;
  expiresAt: string;
}

export interface RoleImpact {
  role: IamRoleSummary;
  affectedUsers: number;
  sessionsInvalidated: boolean;
}

export interface IamUsersQuery {
  search?: string;
  status?: IamUserStatus | '';
  role?: string;
  page?: number;
  size?: number;
  sort?: 'username' | 'display_name' | 'status' | 'last_login_at' | 'last_activity_at' | 'created_at';
  direction?: 'asc' | 'desc';
}

export interface CreateIamUserRequest {
  username: string;
  displayName: string;
  email?: string;
  reason?: string;
}

export interface DeleteIamUserRequest {
  version: number;
  reason: string;
}

export interface UpdateIamUserRequest {
  displayName: string;
  email?: string;
  status: IamUserStatus;
  version: number;
  reason?: string;
}

export interface UpdateIamUserAccessRequest {
  roleIds: string[];
  directPermissions: string[];
  version: number;
  reason?: string;
  confirmed: boolean;
}

export interface UpdateIamRolePermissionsRequest {
  permissions: string[];
  version: number;
  reason?: string;
}

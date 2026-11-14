import { refreshSession, request } from '../http'
import type {
  AclGrant,
  GroupInfo,
  GroupMember,
  LoginResponse,
  PageResult,
  QuotaInfo,
  SessionInfo,
  User
} from '../types'

export interface SetupStatus {
  initialized: boolean
  instanceName: string
  userCount: number
}

export interface SetupPayload {
  instanceName?: string
  username: string
  password: string
  displayName?: string
  libraryName?: string
}

export const authApi = {
  login(payload: { username: string; password: string }): Promise<LoginResponse> {
    return request.post<LoginResponse>('/auth/login', payload, { skipAuthRefresh: true })
  },
  refresh(): Promise<LoginResponse> {
    return refreshSession()
  },
  logout(): Promise<void> {
    return request.post<void>('/auth/logout')
  },
  me(): Promise<User> {
    return request.get<User>('/me')
  },
  updateProfile(payload: {
    displayName?: string
    email?: string
    timezone?: string
    oldPassword?: string
    newPassword?: string
  }): Promise<User> {
    return request.patch<User>('/me', payload)
  },
  setupStatus(): Promise<SetupStatus> {
    return request.get<SetupStatus>('/setup/status', { skipAuthRefresh: true })
  },
  setup(payload: SetupPayload): Promise<LoginResponse> {
    return request.post<LoginResponse>('/setup', payload, { skipAuthRefresh: true })
  },
  sessions(): Promise<SessionInfo[]> {
    return request.get<SessionInfo[]>('/me/sessions')
  },
  revokeSession(id: string): Promise<void> {
    return request.delete<void>(`/me/sessions/${encodeURIComponent(id)}`)
  },
  revokeOtherSessions(): Promise<void> {
    return request.delete<void>('/me/sessions')
  }
}

export const userApi = {
  list(params: { page?: number; size?: number; role?: string; status?: string } = {}): Promise<PageResult<User>> {
    return request.get<PageResult<User>>('/users', { params, silent: true })
  },
  create(payload: Partial<User> & { username: string; password: string }): Promise<User> {
    return request.post<User>('/users', payload, { silent: true })
  },
  update(id: number, payload: Partial<User> & { resetPassword?: string }): Promise<User> {
    return request.patch<User>(`/users/${id}`, payload, { silent: true })
  },
  remove(id: number, mode: 'TRANSFER' | 'PURGE' = 'TRANSFER', transferTo?: number): Promise<void> {
    return request.delete<void>(`/users/${id}`, { params: { mode, transferTo }, silent: true })
  }
}

export const groupApi = {
  list(): Promise<GroupInfo[]> {
    return request.get<GroupInfo[]>('/groups', { silent: true })
  },
  create(payload: { name: string; description?: string }): Promise<GroupInfo> {
    return request.post<GroupInfo>('/groups', payload, { silent: true })
  },
  members(id: number): Promise<GroupMember[]> {
    return request.get<GroupMember[]>(`/groups/${id}/members`, { silent: true })
  },
  addMember(id: number, payload: { userId: number; role: string }): Promise<void> {
    return request.post<void>(`/groups/${id}/members`, payload, { silent: true })
  },
  removeMember(id: number, userId: number): Promise<void> {
    return request.delete<void>(`/groups/${id}/members/${userId}`, { silent: true })
  }
}

export const aclApi = {
  list(params: { resourceType?: string; resourceId?: number } = {}): Promise<AclGrant[]> {
    return request.get<AclGrant[]>('/acl/grants', { params, silent: true })
  },
  create(payload: {
    subjectType: 'USER' | 'GROUP'
    subjectId: number
    resourceType: 'LIBRARY' | 'ALBUM' | 'ASSET'
    resourceId: number
    permission: string
  }): Promise<AclGrant> {
    return request.post<AclGrant>('/acl/grants', payload, { silent: true })
  },
  remove(id: number): Promise<void> {
    return request.delete<void>(`/acl/grants/${id}`, { silent: true })
  }
}

export const quotaApi = {
  get(userId: number): Promise<QuotaInfo> {
    return request.get<QuotaInfo>(`/users/${userId}/quota`, { silent: true })
  },
  update(userId: number, payload: { quotaAssets?: number | null; quotaBytes?: number | null }): Promise<QuotaInfo> {
    return request.put<QuotaInfo>(`/users/${userId}/quota`, payload, { silent: true })
  }
}
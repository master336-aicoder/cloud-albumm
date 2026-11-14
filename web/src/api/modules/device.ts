import { request } from '../http'

export interface PairingCode {
  code: string
  expiresAt: string
  ttlSeconds: number
}

export interface DeviceItem {
  id: number
  deviceId: string
  name: string
  platform: string
  clientVersion?: string
  createdAt?: string
  lastSeenAt?: string
  revoked: boolean
  userDisplayName?: string
}

export const deviceApi = {
  list(): Promise<DeviceItem[]> {
    return request.get<DeviceItem[]>('/device-pairings')
  },
  createPairing(deviceName?: string): Promise<PairingCode> {
    return request.post<PairingCode>('/device-pairings', { deviceName: deviceName || null }, { silent: true })
  },
  revoke(id: number): Promise<void> {
    return request.delete<void>(`/device-pairings/${id}`)
  }
}
import type { ModelReason } from '@/api/modules/face'

export type ReasonCode =
  | 'BACKEND_UNREACHABLE'
  | 'SERVER_ERROR'
  | 'API_MISSING'
  | 'FORBIDDEN'
  | 'DISABLED'
  | 'ENGINE_FAILED'
  | 'MODEL_CORRUPTED'
  | 'MODEL_MISSING'
  | 'NO_LIBRARY'

export type ReasonSeverity = 'error' | 'warning' | 'info'

export const REASON_PRIORITY: ReasonCode[] = [
  'BACKEND_UNREACHABLE',
  'SERVER_ERROR',
  'API_MISSING',
  'FORBIDDEN',
  'DISABLED',
  'ENGINE_FAILED',
  'MODEL_CORRUPTED',
  'MODEL_MISSING',
  'NO_LIBRARY'
]

export interface ReasonText {
  title: string
  summary: string
  hint: string
  severity: ReasonSeverity
}

export const REASON_TEXT: Record<ReasonCode, ReasonText> = {
  BACKEND_UNREACHABLE: {
    title: '后端不可达',
    summary: '无法连接后端服务，暂时无法判断人脸模型状态。',
    hint: '确认后端已启动（默认 http://localhost:8080）后点击“重新检测”。',
    severity: 'error'
  },
  SERVER_ERROR: {
    title: '检测失败（服务异常）',
    summary: '模型状态接口返回服务端错误（5xx），暂时无法判断模型状态。',
    hint: '查看后端日志，恢复后点击“重新检测”。',
    severity: 'error'
  },
  API_MISSING: {
    title: '接口不可用',
    summary: '当前后端版本不包含模型状态接口（/api/v1/ai/models）。',
    hint: '升级后端到包含该接口的版本，或确认反向代理未拦截 /api/v1。',
    severity: 'warning'
  },
  FORBIDDEN: {
    title: '权限不足',
    summary: '当前账号无执行人物识别的权限（需编辑者及以上）。',
    hint: '联系管理员授予 EDITOR 及以上角色后重试。',
    severity: 'warning'
  },
  DISABLED: {
    title: '人脸功能已关闭',
    summary: '服务端已关闭人脸功能（app.ai.face.enabled=false）。',
    hint: '在服务端配置中启用 app.ai.face.enabled 并重启后端。',
    severity: 'warning'
  },
  ENGINE_FAILED: {
    title: '人脸引擎加载失败',
    summary: '模型文件存在，但 ONNX 引擎初始化失败（详见后端日志分类）。',
    hint: '可在系统设置中重新加载引擎；仍失败请重启后端。',
    severity: 'error'
  },
  MODEL_CORRUPTED: {
    title: '模型文件损坏',
    summary: '模型文件过小或不可读（疑似 LFS 指针或下载截断）。',
    hint: '删除损坏文件后执行 pwsh scripts/fetch-face-models.ps1，目标 <数据根>/models/face；或在系统设置的组件与工具包中安装；安装后重启后端。',
    severity: 'error'
  },
  MODEL_MISSING: {
    title: '人脸模型未安装',
    summary: '未检测到本地模型文件，人物识别不可用；聚类仍可用。',
    hint: '执行 pwsh scripts/fetch-face-models.ps1，目标 <数据根>/models/face；或在系统设置的组件与工具包中安装；安装后重启后端。',
    severity: 'warning'
  },
  NO_LIBRARY: {
    title: '未选择媒体库',
    summary: '请先选择媒体库，再执行人物识别或聚类。',
    hint: '在右上角选择媒体库后重试。',
    severity: 'info'
  }
}

export const MODEL_REASON_TO_UI: Record<ModelReason, ReasonCode | null> = {
  OK: null,
  DISABLED: 'DISABLED',
  DIR_MISSING: 'MODEL_MISSING',
  FILE_MISSING: 'MODEL_MISSING',
  FILE_TOO_SMALL: 'MODEL_CORRUPTED',
  UNREADABLE: 'MODEL_CORRUPTED',
  ENGINE_FAILED: 'ENGINE_FAILED'
}

export function pickPrimaryReason(codes: Array<ReasonCode | null | undefined>): ReasonCode | null {
  const present = new Set(codes.filter((code): code is ReasonCode => Boolean(code)))
  return REASON_PRIORITY.find((code) => present.has(code)) ?? null
}
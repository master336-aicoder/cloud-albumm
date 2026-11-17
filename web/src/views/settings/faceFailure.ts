export const FACE_FAILURE_TEXT: Record<string, string> = {
  HTTP_STATUS: '来源不可用（HTTP 状态异常）',
  HTML_RESPONSE: '来源返回网页内容，已拒绝',
  SIZE_INVALID: '文件过小，疑似不完整',
  CHECKSUM_MISMATCH: '文件校验失败',
  NETWORK: '网络连接失败',
  TIMEOUT: '下载超时',
  CANCELLED: '已取消',
  SOURCE_NOT_FOUND: '安装来源未配置',
  MEMBER_MISSING: '压缩包缺少模型成员',
  ARCHIVE_INVALID: '压缩包解析失败',
  LOAD_FAILED: '安装完成但引擎加载失败'
}

export const FACE_STAGE_TEXT: Record<string, string> = {
  DOWNLOAD: '下载中',
  VERIFY: '校验中',
  WRITE: '写入中',
  RELOAD: '重载中',
  DONE: '已完成'
}

export function failureText(category?: string | null): string {
  if (!category) return '未知错误'
  return FACE_FAILURE_TEXT[category] ?? category
}
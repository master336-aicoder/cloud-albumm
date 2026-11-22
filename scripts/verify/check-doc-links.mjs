import fs from 'node:fs'
import path from 'node:path'

const ROOT = process.cwd()
const DOCS = path.join(ROOT, 'docs')
const REPORT = path.join(DOCS, '_reports', 'docs-check.json')
const META_KEYS = ['doc_kind', 'owner', 'last_reviewed', 'update_triggers']

function walk(dir, out = []) {
  if (!fs.existsSync(dir)) return out
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === '_reports' || entry.name === 'node_modules') continue
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) walk(full, out)
    else if (entry.name.endsWith('.md')) out.push(full)
  }
  return out
}

function stripCode(text) {
  return text.replace(/```[\s\S]*?```/g, '').replace(/`[^`]*`/g, '')
}

function collectLinks(text) {
  const links = []
  const re = /\[[^\]]*\]\(([^)]+)\)/g
  let match
  while ((match = re.exec(text)) !== null) links.push(match[1].trim())
  return links
}

function metaOf(text) {
  const match = text.match(/^---\r?\n([\s\S]*?)\r?\n---/)
  if (!match) return null
  const meta = {}
  for (const line of match[1].split(/\r?\n/)) {
    const index = line.indexOf(':')
    if (index > 0) meta[line.slice(0, index).trim()] = line.slice(index + 1).trim()
  }
  return meta
}

const files = walk(DOCS)
const result = {
  ok: false,
  counts: { files: files.length, links: 0 },
  broken: [],
  metaMissing: [],
  caliber: []
}

for (const file of files) {
  const rel = path.relative(DOCS, file).replace(/\\/g, '/')
  const text = fs.readFileSync(file, 'utf8')
  if (rel.startsWith('features/')) {
    continue
  }
  const clean = stripCode(text)

  for (const raw of collectLinks(clean)) {
    if (/^(https?:|mailto:|#)/i.test(raw)) continue
    const target = raw.split('#')[0]
    if (!target) continue
    result.counts.links++
    const resolved = path.resolve(path.dirname(file), target)
    if (!fs.existsSync(resolved)) {
      result.broken.push({ file: `docs/${rel}`, target })
    }
  }

  const isCurrent = !rel.startsWith('features/') && !rel.startsWith('_templates/')
  if (isCurrent && rel !== 'README.md') {
    const meta = metaOf(text)
    const missing = META_KEYS.filter((key) => !meta || !meta[key])
    if (missing.length > 0) result.metaMissing.push({ file: `docs/${rel}`, missing })
  }
}

const strategy = path.join(DOCS, 'testing', 'strategy.md')
if (fs.existsSync(strategy) && !fs.readFileSync(strategy, 'utf8').includes('75')) {
  result.caliber.push('testing/strategy.md: 测试数口径未写 75')
}

const indexFile = path.join(DOCS, 'README.md')
const indexText = fs.existsSync(indexFile) ? fs.readFileSync(indexFile, 'utf8') : ''
const categories = ['产品与范围', '架构', 'API', '数据模型', '部署', '运维', '测试与验收',
  '用户手册', '安全与权限', '备份恢复', '故障排查', '开发规范', '发布与变更']
for (const keyword of categories) {
  if (!indexText.includes(keyword)) result.caliber.push(`docs/README.md 缺少类别：${keyword}`)
}

for (const file of files) {
  const rel = path.relative(DOCS, file).replace(/\\/g, '/')
  if (rel.startsWith('features/')) continue
  const text = stripCode(fs.readFileSync(file, 'utf8'))
  if (text.includes('安装后需重启后端')) {
    result.caliber.push(`docs/${rel}: 仍写“安装后需重启后端”`)
  }
}

result.ok = result.broken.length === 0 && result.metaMissing.length === 0 && result.caliber.length === 0
fs.mkdirSync(path.dirname(REPORT), { recursive: true })
fs.writeFileSync(REPORT, JSON.stringify(result, null, 2))

console.log(`links: broken=${result.broken.length}, total=${result.counts.links}`)
console.log(`meta: missing=${result.metaMissing.length}, files=${result.counts.files}`)
console.log(`caliber: conflicts=${result.caliber.length}`)
if (!result.ok) {
  console.error(JSON.stringify(result, null, 2))
  process.exit(1)
}
process.exit(0)
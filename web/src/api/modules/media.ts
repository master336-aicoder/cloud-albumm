/** 兼容入口：旧代码从 media 模块导入，现按域拆分。 */
export { storageApi } from './storage'
export { libraryApi, assetApi, commentApi, reactionApi } from './library'
export { taskApi } from './task'
export { searchApi } from './search'
export { systemApi } from './system'
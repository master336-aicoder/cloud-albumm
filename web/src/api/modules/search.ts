import { request } from '../http'
import type { PageResult, SearchParams, SearchSuggest, TimelineItem } from '../types'

export const searchApi = {
  search(params: SearchParams): Promise<PageResult<TimelineItem>> {
    return request.get<PageResult<TimelineItem>>('/search', {
      params: {
        ...params,
        tagId: params.tagId?.length ? params.tagId.join(',') : undefined
      }
    })
  },
  suggest(q: string): Promise<SearchSuggest> {
    return request.get<SearchSuggest>('/search/suggest', { params: { q }, silent: true })
  }
}
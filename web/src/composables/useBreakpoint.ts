import { onBeforeUnmount, onMounted, ref } from 'vue'

export function useBreakpoint(query = '(max-width: 767px)') {
  const matches = ref(typeof window !== 'undefined' ? window.matchMedia(query).matches : false)
  let media: MediaQueryList | null = null
  const onChange = (event: MediaQueryListEvent) => {
    matches.value = event.matches
  }

  onMounted(() => {
    media = window.matchMedia(query)
    matches.value = media.matches
    media.addEventListener('change', onChange)
  })

  onBeforeUnmount(() => media?.removeEventListener('change', onChange))

  return { isMobile: matches }
}
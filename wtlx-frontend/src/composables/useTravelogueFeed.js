import { ref, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import request from '../api/request'

// 首页和「看游记」共用推荐排序，各自维护游标和批内已读记录。
export function useTravelogueFeed(isActive = () => true) {
  const travelogues = ref([])
  const travelogueHasMore = ref(true)
  const travelogueLoading = ref(false)
  let cursor = {}

  async function loadMore() {
    if (!isActive() || travelogueLoading.value || !travelogueHasMore.value) return
    travelogueLoading.value = true
    try {
      const { data } = await request.get('/travelogue/hot/cursor', {
        params: { ...cursor, pageSize: 10 }
      })
      const { list, hasMore, lastCreateTime, lastId, seenIds } = data
      const cards = list.map(item => ({ ...item, img: (item.images || '').split(',')[0] }))
      cursor = { lastCreateTime, lastId, seenIds: seenIds.join(',') }
      travelogueHasMore.value = hasMore
      travelogues.value.push(...cards)
    } catch (err) {
      console.error('加载游记失败', err)
      ElMessage.error('加载游记失败')
    } finally {
      travelogueLoading.value = false
    }
  }

  function onWindowScroll() {
    const { scrollTop, clientHeight, scrollHeight } = document.documentElement
    if (scrollTop + clientHeight >= scrollHeight - 300) loadMore()
  }

  onMounted(() => {
    loadMore()
    window.addEventListener('scroll', onWindowScroll)
  })
  onBeforeUnmount(() => window.removeEventListener('scroll', onWindowScroll))

  return { travelogues, travelogueHasMore, travelogueLoading }
}

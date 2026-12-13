import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getMyTravelogues, deleteTravelogue } from '../api/travelogue'

/**
 * 个人主页 · 游记区块状态与操作
 */
export function useProfileTravelogues() {
  const travelogues = ref([])

  async function load() {
    try {
      const res = await getMyTravelogues()
      travelogues.value = res.data || []
    } catch (err) {
      ElMessage.error(err)
    }
  }

  /** 删除游记：成功后直接从列表中剔除，无需重新请求 */
  async function remove(travelogueId) {
    try {
      await deleteTravelogue(travelogueId)
      ElMessage.success('删除成功')
      travelogues.value = travelogues.value.filter(item => item.id !== travelogueId)
    } catch (err) {
      console.error('删除游记失败', err)
      ElMessage.error('删除失败：' + (err.message || err))
    }
  }

  return { travelogues, load, remove }
}

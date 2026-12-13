import request from './request'

/**
 * 游记接口（个人主页"游记"页签使用）
 * 原 Profile.vue 内联的 axios 调用统一收敛到本文件
 */

/** 我的游记列表（GET /travelogue/of/me） */
export function getMyTravelogues() {
  return request.get('/travelogue/of/me')
}

/** 删除游记（DELETE /travelogue/:id） */
export function deleteTravelogue(travelogueId) {
  return request.delete(`/travelogue/${travelogueId}`)
}

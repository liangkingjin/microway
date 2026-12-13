<template>
  <div class="page-container">
    <!-- 顶部：天气 + 内容 tab + 发布 -->
    <div class="home-header">
      <div class="weather-widget">
        <el-icon><Sunny /></el-icon>
        <span class="weather-text">26°C</span>
      </div>
      <div class="hh-tabs">
        <div class="hh-tab" :class="{ active: activeTab === 'recommend' }" @click="switchTab('recommend')">推荐</div>
        <div class="hh-tab" :class="{ active: activeTab === 'follow' }" @click="switchTab('follow')">关注</div>
      </div>
      <div class="hh-publish" @click="toPublishSelect">
        <el-icon><EditPen /></el-icon><span>发布</span>
      </div>
    </div>

    <!-- 推荐页 -->
    <div v-if="activeTab === 'recommend'">
      <!-- 今日精选：热门游记首条做视觉锚点，替代 4 张自动轮播 banner -->
      <div v-if="featuredTravelogue" class="featured" @click="toTravelogueDetail(featuredTravelogue)">
        <div class="featured__cover">
          <img :src="featuredTravelogue.img" :alt="featuredTravelogue.title" class="featured__img">
          <span class="featured__badge">今日精选</span>
        </div>
        <div class="featured__body">
          <div class="featured__title">{{ featuredTravelogue.title }}</div>
          <div class="featured__meta">
            <img :src="featuredTravelogue.icon || '/imgs/icons/default-icon.jpg'" alt="" class="featured__avatar">
            <span>{{ featuredTravelogue.name }}</span>
          </div>
        </div>
      </div>

      <!-- 首页快捷入口 -->
      <div class="quick-entries">
        <div class="quick-entry" v-for="entry in QUICK_ENTRIES" :key="entry.path" @click="router.push(entry.path)">
          <div class="quick-entry__icon"><img :src="entry.icon" :alt="entry.label"></div>
          <div class="quick-entry__label">{{ entry.label }}</div>
        </div>
      </div>

      <div class="section-header">
        <div class="section-title">
          <i class="section-icon"></i>
          <span>为你推荐</span>
        </div>
        <div class="section-more" @click="router.push('/travelogues')">
          查看更多
          <el-icon><ArrowRight /></el-icon>
        </div>
      </div>

      <div class="section-content">
        <div class="top-list-container">
          <div class="recommendation-card" v-for="travelogue in feedTravelogues" :key="travelogue.id" @click="toTravelogueDetail(travelogue)">
            <img :src="travelogue.img" :alt="travelogue.title" :title="travelogue.title" class="card-image">
            <div class="travelogue-info">
              <div class="travelogue-title">{{ travelogue.title }}</div>
              <div class="travelogue-author">
                <img :src="travelogue.icon || '/imgs/icons/default-icon.jpg'" :alt="travelogue.name" :title="travelogue.name" class="author-avatar">
                <span>{{ travelogue.name }}</span>
              </div>
            </div>
          </div>
        </div>
        <!-- 加载/到底提示 -->
        <div class="travelogue-load-status">
          <span v-if="travelogueLoading">加载中...</span>
          <span v-else-if="!travelogueHasMore" class="no-more">— 到底啦，没有更多游记了 —</span>
        </div>
      </div>
    </div>

    <!-- 关注页 -->
    <div v-if="activeTab === 'follow'" class="follow-container">
      <div class="empty-state" v-if="!followedTravelogues || followedTravelogues.length === 0">
        <el-icon style="font-size: 48px; color: #ccc;"><User /></el-icon>
        <p>您还没有关注任何人</p>
        <el-button type="primary" size="small" @click="switchTab('recommend')">去发现更多内容</el-button>
      </div>
      <div v-else class="followed-travelogues">
        <div class="travelogue-card" v-for="travelogue in followedTravelogues" :key="travelogue.id" @click="toTravelogueDetail(travelogue)">
          <div class="travelogue-header">
            <img :src="travelogue.userIcon || '/imgs/icons/default-icon.jpg'" :alt="travelogue.userName" class="user-avatar">
            <span class="user-name">{{ travelogue.userName }}</span>
          </div>
          <div class="travelogue-content">
            <img :src="travelogue.coverImage" :alt="travelogue.title" class="travelogue-image">
            <h3 class="travelogue-title">{{ travelogue.title }}</h3>
            <p class="travelogue-description">{{ travelogue.description }}</p>
          </div>
          <div class="travelogue-footer">
            <span class="travelogue-time">{{ travelogue.createTime }}</span>
            <div class="travelogue-stats">
              <span class="like-count"><el-icon><Pointer /></el-icon> {{ travelogue.likeCount }}</span>
              <span class="comment-count"><el-icon><ChatDotRound /></el-icon> {{ travelogue.commentCount }}</span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <FootBar :active-btn="1" />
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import FootBar from '../components/FootBar.vue'
import request from '../api/request'
import { useTravelogueFeed } from '../composables/useTravelogueFeed'
import { toPlainSummary } from '../utils/travelogueContent'

const router = useRouter()

// 首页只保留 4 个核心入口：内容消费 → AI 规划 → 计划沉淀 → 内容社区
const QUICK_ENTRIES = [
  { label: 'AI 规划', icon: '/imgs/types/人工智能机器人.png', path: '/ai-assistant' },
  { label: '找攻略', icon: '/imgs/types/找攻略.png', path: '/guides' },
  { label: '我的计划', icon: '/imgs/types/旅行清单.png', path: '/travel-plan-list' },
  { label: '看游记', icon: '/imgs/types/看游记.png', path: '/travelogues' }
]

const activeTab = ref('recommend')
const { travelogues, travelogueHasMore, travelogueLoading } = useTravelogueFeed(
  () => activeTab.value === 'recommend'
)
// 首条推荐游记作为「今日精选」大图，其余进入双列信息流，避免重复展示
const featuredTravelogue = computed(() => travelogues.value[0] || null)
const feedTravelogues = computed(() => travelogues.value.slice(1))
const followedTravelogues = ref([])

function toPublishSelect() {
  router.push('/publish-select')
}

function switchTab(tab) {
  activeTab.value = tab
  if (tab === 'follow') {
    loadFollowedTravelogues()
  }
}

function toTravelogueDetail(b) {
  router.push('/travelogue-detail?id=' + b.id)
}

function loadFollowedTravelogues() {
  request.get('/travelogue/of/follow', {
    params: {
      offset: 0,
      lastId: new Date().getTime()
    }
  })
    .then(res => {
      const data = res.data
      if (!data || !data.list) {
        followedTravelogues.value = []
        return
      }
      followedTravelogues.value = data.list.map(travelogue => ({
        id: travelogue.id,
        userIcon: travelogue.icon,
        userName: travelogue.name,
        coverImage: travelogue.images.split(',')[0],
        title: travelogue.title,
        // 卡片摘要只取纯文本：历史数据正文带 <br>，直接插值会把标签当文字露出来
        description: toPlainSummary(travelogue.content),
        createTime: formatTime(travelogue.createTime),
        likeCount: travelogue.liked,
        commentCount: travelogue.comments
      }))
    })
    .catch(err => {
      console.error('加载关注动态失败:', err)
      ElMessage.error('加载关注动态失败')
    })
}

function formatTime(timestamp) {
  const date = new Date(timestamp)
  const now = new Date()
  const diff = now - date
  if (diff < 60000) return '刚刚'
  if (diff < 3600000) return Math.floor(diff / 60000) + '分钟前'
  if (diff < 86400000) return Math.floor(diff / 3600000) + '小时前'
  if (diff < 2592000000) return Math.floor(diff / 86400000) + '天前'
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}
</script>

<style scoped>
/* 以下样式合并自原 index.html <style> 内联块 + css/index.css，原样保留 */
.page-container {
  background: #f8f8f8;
  min-height: 100vh;
  padding-bottom: 60px;
}
.home-header {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 16px;
  background: #fff;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
  position: sticky;
  top: 0;
  z-index: 1000;
}
.weather-widget {
  display: flex;
  align-items: center;
  font-size: 16px;
  color: #333;
}
.weather-widget i {
  font-size: 20px;
  color: #f9a825;
  margin-right: 4px;
}
.weather-text {
  font-size: 14px;
  font-weight: 500;
}
.hh-tabs {
  flex: 1;
  display: flex;
  justify-content: center;
  gap: 20px;
}
.hh-tab {
  position: relative;
  font-size: 15px;
  color: #7a8290;
  padding: 4px 0;
  cursor: pointer;
  transition: color 0.2s;
}
.hh-tab.active {
  color: var(--wt-color-brand);
  font-weight: 600;
}
.hh-tab.active::after {
  content: '';
  position: absolute;
  left: 50%;
  bottom: -3px;
  width: 20px;
  height: 2px;
  border-radius: 1px;
  background: var(--wt-color-brand);
  transform: translateX(-50%);
}
.hh-publish {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 6px 12px;
  border-radius: 20px;
  background: var(--wt-color-brand);
  color: #fff;
  font-size: 13px;
  cursor: pointer;
}
.featured {
  margin: 12px 12px 0;
  background: #fff;
  border-radius: 12px;
  overflow: hidden;
  cursor: pointer;
}
.featured__cover {
  position: relative;
  aspect-ratio: 16 / 9;
  background: #eef1f5;
}
.featured__img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.featured__badge {
  position: absolute;
  top: 10px;
  left: 10px;
  padding: 3px 10px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.92);
  color: var(--wt-color-brand-dark);
  font-size: 12px;
  font-weight: 600;
}
.featured__body { padding: 12px 14px 14px; }
.featured__title {
  font-size: 16px;
  font-weight: 600;
  color: #2c3e50;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.featured__meta {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
  color: #8a9099;
  font-size: 12px;
}
.featured__avatar {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  object-fit: cover;
}
.quick-entries {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
  margin-top: 10px;
  padding: 14px 12px;
  background: #fff;
}
.quick-entry { text-align: center; cursor: pointer; }
.quick-entry__icon {
  width: 46px;
  height: 46px;
  margin: 0 auto 6px;
  border-radius: 50%;
  background: rgba(64, 158, 255, 0.12);
  color: var(--wt-color-brand);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 21px;
  transition: transform 0.2s ease;
}
.quick-entry__icon img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  padding: 6px;
  box-sizing: border-box;
}
.quick-entry:hover .quick-entry__icon { transform: translateY(-2px); }
.quick-entry__label { font-size: 12px; color: #4a5058; }
.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 15px;
  margin-top: 10px;
  background: #fff;
}
.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  color: #333;
  font-weight: 500;
}
.section-icon {
  width: 4px;
  height: 16px;
  background: var(--wt-color-brand);
  border-radius: 2px;
}
.section-more {
  color: #999;
  font-size: 14px;
  display: flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}
.top-list-container {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  padding: 10px;
  padding-bottom: 70px;
}
.top-list-container .recommendation-card {
  margin: 5px;
  width: auto;
}
.top-list-container .card-image {
  height: 150px;
}
.recommendation-card {
  margin: 15px;
  border-radius: 12px;
  overflow: hidden;
  background: #fff;
  position: relative;
  box-shadow: 0 2px 10px rgba(0,0,0,0.05);
}
.card-image {
  width: 100%;
  height: 200px;
  object-fit: cover;
  display: block;
}
.travelogue-info {
  padding: 10px;
}
.travelogue-title {
  font-size: 14px;
  color: #333;
  margin-bottom: 8px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.travelogue-author {
  display: flex;
  align-items: center;
  gap: 6px;
}
.author-avatar {
  width: 20px;
  height: 20px;
  border-radius: 50%;
}
.travelogue-author span {
  font-size: 12px;
  color: #666;
}
.travelogue-load-status {
  text-align: center;
  padding: 14px 0 60px;
  font-size: 13px;
  color: #999;
}
.follow-container {
  padding: 12px;
  min-height: calc(100vh - 100px);
  background: #f8f8f8;
  padding-bottom: 60px;
}
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  text-align: center;
}
.empty-state p {
  color: #909399;
  margin-bottom: 16px;
}
.followed-travelogues {
  padding: 8px;
}
.travelogue-card {
  background: #fff;
  border-radius: 12px;
  margin-bottom: 16px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.05);
  overflow: hidden;
}
.travelogue-header {
  display: flex;
  align-items: center;
  padding: 12px;
  border-bottom: 1px solid #f5f5f5;
}
.user-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  margin-right: 12px;
}
.user-name {
  font-size: 14px;
  font-weight: 500;
  color: #333;
}
.travelogue-content {
  padding: 12px;
}
.travelogue-image {
  width: 100%;
  height: 200px;
  object-fit: cover;
  border-radius: 8px;
  margin-bottom: 12px;
}
.travelogue-description {
  font-size: 14px;
  color: #666;
  line-height: 1.5;
  margin-bottom: 12px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.travelogue-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px;
  border-top: 1px solid #f5f5f5;
}
.travelogue-time {
  font-size: 12px;
  color: #999;
}
.travelogue-stats {
  display: flex;
  align-items: center;
  gap: 16px;
}
.like-count,
.comment-count {
  display: flex;
  align-items: center;
  font-size: 12px;
  color: #999;
}
.like-count i,
.comment-count i {
  margin-right: 4px;
  font-size: 14px;
}
</style>

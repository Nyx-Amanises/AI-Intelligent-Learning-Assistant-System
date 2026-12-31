<template>
  <ResourceCover :title="title" :subject="subject" :cover-url="imageUrl" />
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import ResourceCover from './ResourceCover.vue'
import { getMaterialCoverApi } from '@/api/modules/material'
import { useUserStore } from '@/stores/user'

const props = withDefaults(
  defineProps<{
    materialId: number
    title: string
    subject?: string
    coverUrl?: string | null
  }>(),
  { subject: '' }
)
const user = useUserStore()
const imageUrl = ref('')

// 公开资源封面直接使用原地址（与「找资料」一致）；私有上传封面通过鉴权接口读取，令牌不放进图片 URL。
watch(
  () => [props.materialId, props.coverUrl, user.token] as const,
  async ([id, coverUrl, token], _, onCleanup) => {
    const url = coverUrl?.trim() || ''
    // 只为当前资料的私有封面发鉴权请求，公共上传教材等其他地址由 ResourceCover 统一校验。
    if (url.split('?')[0] !== `/api/material/${id}/cover`) {
      imageUrl.value = url
      return
    }
    imageUrl.value = ''
    if (!token) return
    const controller = new AbortController()
    let objectUrl = ''
    onCleanup(() => {
      controller.abort()
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    })
    try {
      const response = await getMaterialCoverApi(id, controller.signal)
      if (controller.signal.aborted || !response.data.type.startsWith('image/')) return
      objectUrl = URL.createObjectURL(response.data)
      imageUrl.value = objectUrl
    } catch {
      // 无封面或暂时加载失败时保留默认图，不影响阅读资料。
    }
  },
  { immediate: true }
)
</script>

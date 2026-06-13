<script setup lang="ts">
/**
 * 通用统计卡片：用于首页与各业务看板顶部的 KPI 展示。
 */
defineProps<{
  title: string
  value: string | number
  suffix?: string
  color?: string
  description?: string
}>()
</script>

<template>
  <div class="stat-card">
    <div class="stat-card__title">{{ title }}</div>
    <div class="stat-card__value" :style="{ color: color ?? '#1677ff' }">
      {{ value }}<span v-if="suffix" class="stat-card__suffix">{{ suffix }}</span>
    </div>
    <div v-if="description" class="stat-card__desc">{{ description }}</div>
  </div>
</template>

<style scoped lang="scss">
.stat-card {
  background: #fff;
  border-radius: 8px;
  padding: 18px 20px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);

  &__title {
    font-size: 13px;
    color: #8c8c8c;
    margin-bottom: 8px;
  }

  &__value {
    font-size: 28px;
    font-weight: 700;
    line-height: 1.2;
  }

  &__suffix {
    font-size: 14px;
    margin-left: 4px;
    font-weight: 400;
  }

  &__desc {
    margin-top: 8px;
    font-size: 12px;
    color: #bfbfbf;
  }
}
</style>

<template>
  <div class="error-page">
    <h1>403</h1>
    <p>您没有访问该页面的权限</p>
    <el-button type="primary" @click="$router.push('/dashboard')">返回首页</el-button>
  </div>
</template>

<style scoped>
.error-page {
  min-height: 60vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #8c8c8c;
}
h1 {
  font-size: 72px;
  margin: 0;
  color: #fa8c16;
}
</style>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { resetDynamicRoutesFlag, setupDynamicRoutes } from '@/router'
import { flattenMenuPaths } from '@/utils/permission'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const loading = ref(false)
const form = reactive({
  username: 'admin',
  password: '',
})

async function handleLogin() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const res = await auth.login(form.username, form.password)
    if (res.mustChangePassword) {
      ElMessage.warning('登录成功，请尽快修改密码')
    } else {
      ElMessage.success('登录成功')
    }
    resetDynamicRoutesFlag()
    setupDynamicRoutes(flattenMenuPaths(auth.menus))
    const redirect = (route.query.redirect as string) || '/dashboard'
    router.push(redirect)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="login-card">
      <h1 class="login-card__title">智慧供水管网管理系统</h1>
      <p class="login-card__subtitle">Java 后端联调 · RBAC 权限控制</p>
      <el-form label-position="top" @submit.prevent="handleLogin">
        <el-form-item label="用户名">
          <el-input v-model="form.username" placeholder="admin" size="large" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            size="large"
            show-password
            @keyup.enter="handleLogin"
          />
        </el-form-item>
        <el-button type="primary" size="large" class="login-btn" :loading="loading" @click="handleLogin">
          登 录
        </el-button>
      </el-form>
      <p class="login-tip">默认管理员：admin / Admin@12345</p>
    </div>
  </div>
</template>

<style scoped lang="scss">
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #e6f4ff 0%, #f0f2f5 50%, #d6e4ff 100%);
}

.login-card {
  width: 400px;
  background: #fff;
  border-radius: 12px;
  padding: 40px 36px 32px;
  box-shadow: 0 8px 32px rgba(22, 119, 255, 0.12);

  &__title {
    margin: 0 0 8px;
    font-size: 22px;
    text-align: center;
    color: #1677ff;
  }

  &__subtitle {
    margin: 0 0 28px;
    text-align: center;
    color: #8c8c8c;
    font-size: 13px;
  }
}

.login-btn {
  width: 100%;
  margin-top: 8px;
}

.login-tip {
  margin: 16px 0 0;
  text-align: center;
  font-size: 12px;
  color: #bfbfbf;
}
</style>

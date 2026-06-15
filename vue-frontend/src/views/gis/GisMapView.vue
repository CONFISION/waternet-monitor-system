<script setup lang="ts">
import { ref, onMounted, onUnmounted, computed } from 'vue'
import { ElMessage } from 'element-plus'
import OlMapView from '@/components/gis/OlMapView.vue'
import { useDashboardWs } from '@/composables/useDashboardWs'
import { fetchGisOverview, fetchEmergencyActive, clearEmergencyActive } from '@/api/gis'
import { fetchDeviceList } from '@/api/device'
import { simulateBurst } from '@/api/emergency'
import { fetchDmaZoneList } from '@/api/dma'
import type { GisLayerOptions, GisOverviewResponse } from '@/types/gis'
import type { DeviceResponse } from '@/types/device'
import type { BurstSimulateResponse, BurstPipeInput } from '@/types/emergency'
import type { DmaZoneResponse } from '@/types/dma'
import type { EmergencyActiveState } from '@/types/emergency'

/** 管网一张图：压力/流量分布 + 漏损热力 + 声波漏点 + 爆管应急 */
const loading = ref(false)
const simulating = ref(false)
const overview = ref<GisOverviewResponse | null>(null)
const devices = ref<DeviceResponse[]>([])
const zones = ref<DmaZoneResponse[]>([])
const activeEmergency = ref<EmergencyActiveState | null>(null)

const { snapshot } = useDashboardWs()

const layers = ref<GisLayerOptions>({
  showPressure: true,
  showFlow: true,
  showHeatmap: true,
  showLeakPoints: true,
  showEmergency: true,
})

const emergencyResult = computed<BurstSimulateResponse | null>(() => {
  if (!layers.value.showEmergency) return null
  return activeEmergency.value?.simulation ?? null
})

const telemetry = computed(() => {
  if (snapshot.value?.deviceReadings?.length) {
    return snapshot.value.deviceReadings
  }
  return overview.value?.deviceReadings ?? []
})

const emergencyForm = ref({
  zoneId: 1 as number | undefined,
  fromNode: 'DC01-IN',
  toNode: 'DC01-TA',
  diameterMm: 200,
  scenarioNote: '爆管关阀演练',
})

let refreshTimer: ReturnType<typeof setInterval> | null = null

async function loadOverview() {
  loading.value = true
  try {
    const [data, zoneList, deviceList, active] = await Promise.all([
      fetchGisOverview(),
      zones.value.length ? Promise.resolve(zones.value) : fetchDmaZoneList(),
      devices.value.length ? Promise.resolve(devices.value) : fetchDeviceList(),
      fetchEmergencyActive().catch(() => ({ active: false } as EmergencyActiveState)),
    ])
    overview.value = data
    devices.value = deviceList
    zones.value = zoneList
    activeEmergency.value = active
    if (zoneList.length && !emergencyForm.value.zoneId) {
      emergencyForm.value.zoneId = zoneList[0].zoneId
    }
  } finally {
    loading.value = false
  }
}

async function refreshActiveEmergency() {
  try {
    activeEmergency.value = await fetchEmergencyActive()
  } catch {
    // 权限不足时忽略
  }
}

function onZoneChange(zoneId: number) {
  const prefix = zoneId === 1 ? 'DC01' : zoneId === 2 ? 'XC02' : 'NC03'
  emergencyForm.value.fromNode = `${prefix}-IN`
  emergencyForm.value.toNode = `${prefix}-TA`
}

async function runEmergencySimulate() {
  const burstPipes: BurstPipeInput[] = [{
    fromNode: emergencyForm.value.fromNode.trim(),
    toNode: emergencyForm.value.toNode.trim(),
    diameterMm: emergencyForm.value.diameterMm,
    priority: 1,
  }]
  simulating.value = true
  try {
    const result = await simulateBurst({
      zoneId: emergencyForm.value.zoneId,
      burstPipes,
      scenarioNote: emergencyForm.value.scenarioNote,
    })
    activeEmergency.value = {
      active: true,
      triggerSource: 'MANUAL',
      detectedAt: new Date().toISOString(),
      simulation: result,
    }
    layers.value.showEmergency = true
    ElMessage.success(`推演完成：关阀 ${result.valveCloseCount} 处，停水 ${result.unservedDeviceCount} 台`)
  } finally {
    simulating.value = false
  }
}

async function handleClearEmergency() {
  await clearEmergencyActive()
  activeEmergency.value = { active: false }
}

onMounted(() => {
  loadOverview()
  refreshTimer = setInterval(() => {
    loadOverview()
    refreshActiveEmergency()
  }, 15_000)
})

onUnmounted(() => {
  if (refreshTimer) clearInterval(refreshTimer)
})
</script>

<template>
  <div class="page-container gis-page">
    <div class="page-header">
      <div>
        <h2>管网一张图</h2>
        <p class="subtitle">动态展示管网压力、流量分布、漏损热力与声波漏点定位</p>
      </div>
      <el-tag v-if="activeEmergency?.active" type="danger" effect="dark">
        爆管应急态势进行中
        <span v-if="activeEmergency.triggerSource === 'AUTO_CPP'">（自动检测）</span>
      </el-tag>
    </div>

    <div class="gis-layout" v-loading="loading">
      <aside class="side-panel page-card">
        <h3>图层控制</h3>
        <el-checkbox v-model="layers.showPressure">压力分布（管段/设备着色）</el-checkbox>
        <el-checkbox v-model="layers.showFlow">流量分布（管段粗细）</el-checkbox>
        <el-checkbox v-model="layers.showHeatmap">漏损区域热力图</el-checkbox>
        <el-checkbox v-model="layers.showLeakPoints">声波漏点定位（&lt;2m）</el-checkbox>
        <el-checkbox v-model="layers.showEmergency">爆管应急态势</el-checkbox>

        <el-divider />

        <h3>图例</h3>
        <div class="legend-row">
          <span class="legend-bar pressure" />
          <span>压力：低→高（蓝→红）</span>
        </div>
        <div class="legend-row">
          <span class="legend-dot leak" />
          <span>漏点 ±误差圆</span>
        </div>

        <el-divider />

        <h3>爆管分析关阀</h3>
        <el-alert
          v-if="activeEmergency?.active"
          :title="`自动/手工推演 · ${activeEmergency.triggerDeviceName ?? '手工指定'}`"
          type="error"
          :closable="false"
          show-icon
          style="margin-bottom: 8px"
        />
        <el-form label-width="80px" size="small">
          <el-form-item label="DMA分区">
            <el-select v-model="emergencyForm.zoneId" style="width: 100%" @change="onZoneChange">
              <el-option v-for="z in zones" :key="z.zoneId" :label="z.zoneName" :value="z.zoneId" />
            </el-select>
          </el-form-item>
          <el-form-item label="爆管管段">
            <el-input v-model="emergencyForm.fromNode" placeholder="起点" style="margin-bottom: 4px" />
            <el-input v-model="emergencyForm.toNode" placeholder="终点" />
          </el-form-item>
          <el-form-item>
            <el-button type="danger" :loading="simulating" @click="runEmergencySimulate">执行关阀推演</el-button>
            <el-button v-if="activeEmergency?.active" @click="handleClearEmergency">清除态势</el-button>
          </el-form-item>
        </el-form>

        <template v-if="emergencyResult">
          <el-descriptions :column="1" size="small" border>
            <el-descriptions-item label="关阀数">{{ emergencyResult.valveCloseCount }}</el-descriptions-item>
            <el-descriptions-item label="停水设备">{{ emergencyResult.unservedDeviceCount }}</el-descriptions-item>
            <el-descriptions-item label="正常供水">{{ emergencyResult.servedDeviceCount }}</el-descriptions-item>
          </el-descriptions>

          <h4 class="sub-title">最优关阀方案</h4>
          <el-tag v-for="label in emergencyResult.closedValveLabels" :key="label" type="warning" class="tag-block">
            {{ label }}
          </el-tag>

          <h4 class="sub-title">停水通知范围</h4>
          <div v-for="notify in emergencyResult.outageNotifications" :key="notify.zoneId" class="notify-card">
            <strong>{{ notify.zoneName }}</strong>
            <p>{{ notify.notifyMessage }}</p>
            <el-tag v-for="dev in notify.affectedDevices" :key="dev" size="small" class="mini-tag">{{ dev }}</el-tag>
          </div>

          <h4 class="sub-title">抢修方案</h4>
          <ul class="action-list">
            <li v-for="(act, idx) in emergencyResult.actionPlan" :key="idx">
              <strong>{{ act.title }}</strong> — {{ act.detail }}
            </li>
          </ul>
        </template>

        <template v-if="overview?.leakPoints?.length">
          <el-divider />
          <h3>声波漏点（{{ overview.leakPoints.length }}）</h3>
          <div v-for="p in overview.leakPoints" :key="p.leakId" class="leak-card">
            <strong>{{ p.zoneName }}</strong>
            <p>管段 {{ p.pipeSegment }} · 误差 {{ p.errorRadiusM }}m · 置信度 {{ (p.confidence * 100).toFixed(0) }}%</p>
            <p class="muted">{{ p.evidence }}</p>
          </div>
        </template>
      </aside>

      <div class="page-card map-wrap">
        <div class="map-legend">
          <span class="legend-title">设备图例</span>
          <el-tag class="legend-tag" type="primary" effect="dark">压力计</el-tag>
          <el-tag class="legend-tag" color="#722ed1" effect="dark">噪声仪</el-tag>
          <el-tag class="legend-tag" type="warning" effect="dark">阀门</el-tag>
          <el-tag class="legend-tag" type="success" effect="dark">流量计</el-tag>
          <el-tag class="legend-tag legend-offline" effect="plain">灰色=离线</el-tag>
        </div>
        <OlMapView
          v-if="overview"
          :devices="devices"
          :pipe-segments="overview.pipeSegments"
          :leak-points="overview.leakPoints"
          :balance-records="overview.balanceRecords"
          :telemetry="telemetry"
          :layers="layers"
          :emergency-result="emergencyResult"
        />
      </div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.gis-page .page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;

  h2 {
    margin: 0 0 4px;
  }
}

.subtitle {
  margin: 0;
  font-size: 13px;
  color: #8c8c8c;
}

.gis-layout {
  display: flex;
  gap: 16px;
  align-items: stretch;
  min-height: calc(100vh - 180px);
}

.side-panel {
  width: 340px;
  flex-shrink: 0;
  padding: 16px;
  max-height: calc(100vh - 140px);
  overflow-y: auto;

  h3 {
    margin: 0 0 10px;
    font-size: 15px;
  }

  .sub-title {
    margin: 14px 0 8px;
    font-size: 13px;
    color: #595959;
  }
}

.map-wrap {
  flex: 1;
  min-width: 0;
  min-height: 520px;
  display: flex;
  flex-direction: column;
}

.map-legend {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  padding: 10px 12px;
  background: #fafafa;
  border-radius: 8px;
  border: 1px solid #f0f0f0;
}

.legend-title {
  font-size: 16px;
  font-weight: 600;
  color: #262626;
  margin-right: 6px;
}

.legend-tag {
  font-size: 15px !important;
  padding: 10px 16px !important;
  height: auto !important;
  line-height: 1.4 !important;
}

.legend-offline {
  font-size: 14px !important;
  color: #8c8c8c !important;
  border-color: #d9d9d9 !important;
}

.map-wrap :deep(.ol-map) {
  flex: 1;
  min-height: 460px;
}

.legend-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #595959;
  margin-bottom: 6px;
}

.legend-bar.pressure {
  width: 48px;
  height: 8px;
  border-radius: 4px;
  background: linear-gradient(to right, #313695, #fdae61, #d73027);
}

.legend-dot.leak {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: #ff4d4f;
  border: 2px solid #fff;
  box-shadow: 0 0 0 1px #ff4d4f;
}

.tag-block,
.mini-tag {
  margin: 0 4px 4px 0;
}

.notify-card,
.leak-card {
  font-size: 12px;
  padding: 8px;
  margin-bottom: 8px;
  background: #fafafa;
  border-radius: 6px;
  border: 1px solid #f0f0f0;

  p {
    margin: 4px 0;
    line-height: 1.5;
  }
}

.muted {
  color: #8c8c8c;
}

.action-list {
  margin: 0;
  padding-left: 18px;
  font-size: 12px;
  color: #595959;
  line-height: 1.6;
}
</style>

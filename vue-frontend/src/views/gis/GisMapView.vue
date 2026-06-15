<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import { ElMessage } from 'element-plus'
import OlMapView from '@/components/gis/OlMapView.vue'
import { fetchDeviceList } from '@/api/device'
import { fetchBalanceAll, fetchDmaZoneList } from '@/api/dma'
import { simulateBurst } from '@/api/emergency'
import type { DeviceResponse } from '@/types/device'
import type { BalanceSingleResult, DmaZoneResponse } from '@/types/dma'
import type { BurstSimulateResponse, BurstPipeInput } from '@/types/emergency'

/** 管网 GIS：底图 / 热力图 / 应急推演 */
const activeTab = ref<'map' | 'heatmap' | 'emergency'>('map')
const devices = ref<DeviceResponse[]>([])
const balanceRecords = ref<BalanceSingleResult[]>([])
const zones = ref<DmaZoneResponse[]>([])
const loading = ref(false)
const simulating = ref(false)

const emergencyResult = ref<BurstSimulateResponse | null>(null)

const emergencyForm = ref({
  zoneId: 1 as number | undefined,
  fromNode: 'DC01-IN',
  toNode: 'DC01-TA',
  diameterMm: 200,
  scenarioNote: '东城主干支管爆管演练',
})

const mapMode = computed(() => (activeTab.value === 'heatmap' ? 'heatmap' : 'map'))

async function loadData() {
  loading.value = true
  try {
    const [deviceList, balance, zoneList] = await Promise.all([
      fetchDeviceList(),
      fetchBalanceAll('DAY'),
      fetchDmaZoneList(),
    ])
    devices.value = deviceList
    balanceRecords.value = balance.records
    zones.value = zoneList
    if (zoneList.length && !emergencyForm.value.zoneId) {
      emergencyForm.value.zoneId = zoneList[0].zoneId
    }
  } finally {
    loading.value = false
  }
}

/** 根据分区切换默认爆管节点对 */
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
    emergencyResult.value = await simulateBurst({
      zoneId: emergencyForm.value.zoneId,
      burstPipes,
      scenarioNote: emergencyForm.value.scenarioNote,
    })
    activeTab.value = 'emergency'
    ElMessage.success(`推演完成：关阀 ${emergencyResult.value.valveCloseCount} 处，停水设备 ${emergencyResult.value.unservedDeviceCount} 台`)
  } finally {
    simulating.value = false
  }
}

function clearEmergencyOverlay() {
  emergencyResult.value = null
}

onMounted(loadData)
</script>

<template>
  <div class="page-container gis-page">
    <div class="page-header">
      <h2>管网 GIS</h2>
      <el-radio-group v-model="activeTab">
        <el-radio-button value="map">底图与设备标注</el-radio-button>
        <el-radio-button value="heatmap">漏损热力图</el-radio-button>
        <el-radio-button value="emergency">应急推演</el-radio-button>
      </el-radio-group>
    </div>

    <div class="gis-layout" v-loading="loading">
      <aside v-if="activeTab === 'emergency'" class="emergency-panel page-card">
        <h3>爆管关阀推演</h3>
        <el-form label-width="88px" size="small">
          <el-form-item label="DMA分区">
            <el-select
              v-model="emergencyForm.zoneId"
              style="width: 100%"
              @change="onZoneChange"
            >
              <el-option
                v-for="z in zones"
                :key="z.zoneId"
                :label="z.zoneName"
                :value="z.zoneId"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="爆管起点">
            <el-input v-model="emergencyForm.fromNode" placeholder="如 DC01-IN" />
          </el-form-item>
          <el-form-item label="爆管终点">
            <el-input v-model="emergencyForm.toNode" placeholder="如 DC01-TA" />
          </el-form-item>
          <el-form-item label="管径(mm)">
            <el-input-number v-model="emergencyForm.diameterMm" :min="50" :max="1200" />
          </el-form-item>
          <el-form-item label="场景备注">
            <el-input v-model="emergencyForm.scenarioNote" type="textarea" :rows="2" />
          </el-form-item>
          <el-form-item>
            <el-button type="danger" :loading="simulating" @click="runEmergencySimulate">
              执行推演
            </el-button>
            <el-button v-if="emergencyResult" @click="clearEmergencyOverlay">清除图层</el-button>
          </el-form-item>
        </el-form>

        <template v-if="emergencyResult">
          <el-divider />
          <el-descriptions :column="1" size="small" border>
            <el-descriptions-item label="关阀数">{{ emergencyResult.valveCloseCount }}</el-descriptions-item>
            <el-descriptions-item label="停水设备">{{ emergencyResult.unservedDeviceCount }}</el-descriptions-item>
            <el-descriptions-item label="正常供水">{{ emergencyResult.servedDeviceCount }}</el-descriptions-item>
          </el-descriptions>

          <h4 class="sub-title">关闭阀门</h4>
          <el-tag
            v-for="label in emergencyResult.closedValveLabels"
            :key="label"
            type="warning"
            class="tag-block"
          >{{ label }}</el-tag>

          <h4 class="sub-title">损坏 / 停水设备</h4>
          <el-table :data="emergencyResult.affectedDevices" size="small" max-height="160">
            <el-table-column prop="deviceName" label="设备" />
            <el-table-column prop="status" label="状态" width="80">
              <template #default="{ row }">
                <el-tag :type="row.status === 'DAMAGED' ? 'danger' : 'warning'" size="small">
                  {{ row.status === 'DAMAGED' ? '损坏' : '停水' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>

          <h4 class="sub-title">处置建议</h4>
          <ul class="action-list">
            <li v-for="(act, idx) in emergencyResult.actionPlan" :key="idx">
              <strong>{{ act.title }}</strong> — {{ act.detail }}
            </li>
          </ul>
        </template>
      </aside>

      <div class="page-card map-wrap">
        <div class="legend" v-if="activeTab === 'map'">
          <el-tag type="primary">压力计</el-tag>
          <el-tag color="#722ed1" style="color:#fff;border:none">噪声仪</el-tag>
          <el-tag type="warning">阀门</el-tag>
          <el-tag type="success">流量计</el-tag>
          <span class="legend-hint">灰色=离线</span>
        </div>
        <div class="legend" v-else-if="activeTab === 'heatmap'">
          <span>热力强度 = 产销差率（红区=高漏损风险）</span>
          <el-tag type="danger">超标 {{ balanceRecords.filter(r => r.isOverLimit).length }} 个分区</el-tag>
        </div>
        <div class="legend" v-else>
          <el-tag type="danger">红色粗线=爆管</el-tag>
          <el-tag type="warning">橙色虚线=停水管段</el-tag>
          <el-tag color="#ffccc7" style="border:none;color:#cf1322">浅红区域=停水范围</el-tag>
          <el-tag type="danger" effect="dark">损坏设备</el-tag>
        </div>

        <div class="map-container">
          <OlMapView
            :devices="devices"
            :balance-records="balanceRecords"
            :mode="mapMode"
            :emergency-result="activeTab === 'emergency' ? emergencyResult : null"
          />
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.gis-page .page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.gis-layout {
  display: flex;
  gap: 16px;
  align-items: stretch;
}

.emergency-panel {
  width: 320px;
  flex-shrink: 0;
  padding: 16px;
  max-height: calc(100vh - 140px);
  overflow-y: auto;

  h3 {
    margin: 0 0 12px;
    font-size: 16px;
  }

  .sub-title {
    margin: 16px 0 8px;
    font-size: 14px;
    color: #595959;
  }
}

.map-wrap {
  flex: 1;
  min-width: 0;
}

.tag-block {
  display: block;
  margin-bottom: 6px;
  white-space: normal;
  height: auto;
}

.action-list {
  margin: 0;
  padding-left: 18px;
  font-size: 12px;
  color: #595959;
  line-height: 1.6;
}

.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 12px;
  font-size: 13px;
}

.legend-hint {
  color: #8c8c8c;
  margin-left: 8px;
}
</style>

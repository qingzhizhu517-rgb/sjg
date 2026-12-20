<template>
  <div class="data-table-wrapper fade-in-up">
    <div class="table-toolbar">
      <div class="search-group">
        <el-input
          v-model="keyword"
          placeholder="搜索..."
          style="width: 260px;"
          @keyup.enter="search"
          @clear="search"
          clearable
          prefix-icon="Search"
        />
        <el-button class="btn-outline" @click="search">
          <el-icon><Search /></el-icon>
          搜索
        </el-button>
        <slot name="toolbar" :search="search" />
      </div>
      <div v-if="onImport || onAdd" class="action-group">
        <el-button v-if="onImport" class="btn-outline" :disabled="acting" @click="runAction(onImport)">
          <el-icon><Upload /></el-icon>
          批量导入
        </el-button>
        <el-button v-if="onAdd" class="btn-zhu" type="primary" :disabled="acting" @click="runAction(onAdd)">
          <el-icon><Plus /></el-icon>
          新增
        </el-button>
      </div>
    </div>

    <div v-if="error" class="table-error" role="alert">
      <el-icon><WarningFilled /></el-icon>
      <span>{{ error }}</span>
      <el-button link type="primary" @click="fetch">
        <el-icon><Refresh /></el-icon>
        重试
      </el-button>
    </div>

    <el-table :data="data" v-loading="loading" stripe class="traditional-table" style="width: 100%; height: 100%">
      <slot />
      <el-table-column v-if="onEdit || onDelete || $slots.actions" label="操作" :width="actionWidth" fixed="right">
        <template #default="{ row }">
          <el-button v-if="onEdit" type="primary" link class="action-link edit" :disabled="acting" @click="runAction(onEdit, row)">
            <el-icon><Edit /></el-icon>
            编辑
          </el-button>
          <slot name="actions" :row="row" :busy="acting" :run="runAction" />
          <el-button v-if="onDelete && (!canDelete || canDelete(row))" type="danger" link class="action-link delete"
            :disabled="acting" @click="runAction(onDelete, row)">
            <el-icon><Delete /></el-icon>
            删除
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      class="traditional-pagination"
      :current-page="page"
      :page-size="size"
      :total="total"
      :page-sizes="[10, 20, 50]"
      layout="total, sizes, prev, pager, next"
      @update:current-page="changePage"
      @update:page-size="changeSize"
    />
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'

// Vue 将 @add、@edit 等监听器作为回调传入。未接入的动作不会生成按钮。
const props = defineProps({
  fetchFn: { type: Function, required: true },
  onAdd: Function,
  onEdit: Function,
  onImport: Function,
  onDelete: Function,
  canDelete: Function,
  actionWidth: { type: [Number, String], default: 200 },
})

const data = ref([])
const loading = ref(false)
const acting = ref(false)
const error = ref('')
const keyword = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)
let requestNumber = 0
let disposed = false

const runAction = async (action, row) => {
  if (acting.value || disposed) return
  acting.value = true
  try {
    await action(row)
  } finally {
    acting.value = false
  }
}

const fetch = async () => {
  if (disposed) return
  const request = ++requestNumber
  loading.value = true
  error.value = ''
  try {
    const result = await props.fetchFn(page.value, size.value, keyword.value)
    if (request !== requestNumber) return
    total.value = Number(result?.total) || 0
    const lastPage = Math.max(1, Math.ceil(total.value / size.value))
    if (page.value > lastPage) {
      page.value = lastPage
      return fetch()
    }
    data.value = Array.isArray(result?.records) ? result.records : []
  } catch (e) {
    if (request !== requestNumber) return
    data.value = []
    total.value = 0
    error.value = e?.message || '列表暂时无法加载，请稍后重试'
  } finally {
    if (request === requestNumber) loading.value = false
  }
}

const search = () => { page.value = 1; return fetch() }
const changePage = (next) => {
  if (next === page.value) return
  page.value = next
  return fetch()
}
const changeSize = (next) => {
  size.value = next
  return search()
}

onMounted(fetch)
onBeforeUnmount(() => { disposed = true; requestNumber++ })

defineExpose({ fetch, search })
</script>

<style scoped>
.traditional-table :deep(.el-table__header th) {
  background: #FAF6EF !important;
  font-family: var(--font-body);
  font-weight: 600;
  font-size: 13px;
  color: var(--text-secondary);
  letter-spacing: 0.5px;
}

.traditional-table :deep(.el-table__row td) {
  font-family: var(--font-body);
  font-size: 14px;
  color: var(--text-primary);
}

.traditional-table :deep(.el-table__row:hover > td) {
  background: #FDF9F2 !important;
}

.traditional-pagination {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--border-light);
  justify-content: flex-end;
}

.table-error {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 0 14px;
  padding: 10px 12px;
  border: 1px solid #F1B8B0;
  background: #FFF4F2;
  color: #9B2C1F;
  font-size: 13px;
}

.table-error .el-button {
  margin-left: auto;
}
</style>

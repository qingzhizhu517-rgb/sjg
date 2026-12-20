<template>
  <div class="page-container">
    <div class="page-title">文化条目管理</div>
    <DataTable ref="table" :fetchFn="fetchItems" :actionWidth="315"
      @add="openAdd" @edit="openEdit" @delete="handleDelete">
      <template #toolbar="{ search }">
        <el-select v-model="category" placeholder="类别" style="width: 140px;" @change="search">
          <el-option v-for="c in categories" :key="c.key" :label="c.name" :value="c.key" />
        </el-select>
        <el-select v-model="status" placeholder="状态" clearable style="width: 120px;" @change="search">
          <el-option label="草稿" value="draft" />
          <el-option label="待审核" value="needs_review" />
          <el-option label="已发布" value="published" />
        </el-select>
      </template>
      <el-table-column type="index" label="序号" width="70" />
      <el-table-column prop="title" label="名称" width="180" />
      <el-table-column prop="region" label="区域" width="90">
        <template #default="{ row }">{{ row.region || '全域' }}</template>
      </el-table-column>
      <el-table-column prop="summary" label="简介" show-overflow-tooltip />
      <el-table-column prop="source" label="来源" width="80">
        <template #default="{ row }">
          <el-tag size="small" :type="row.source === 'ai' ? 'info' : 'success'">
            {{ row.source === 'ai' ? 'AI' : '人工' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="条目状态" width="104">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status === 'published' ? 'success' : 'warning'" effect="dark">
            {{ { published: '已发布', draft: '草稿', needs_review: '待审核' }[row.status] || '未知' }}
          </el-tag>
        </template>
      </el-table-column>
      <template #actions="{ row, busy, run }">
        <el-button type="primary" link class="action-link" :disabled="busy" @click="openReview(row)">
          {{ row.status === 'published' ? '查看审核' : '前往审核' }}
        </el-button>
        <el-button v-if="row.status === 'published'" type="warning" link class="action-link"
          :disabled="busy" @click="run(withdraw, row)">下架</el-button>
      </template>
    </DataTable>

    <FormDialog review-required :visible="dialogVisible" :isEdit="isEdit" :initialData="current" :submitFn="handleSubmit"
      @close="dialogVisible = false" @success="table.fetch()">
      <template #default="{ form }">
        <el-form-item label="类别" required>
          <el-select v-model="form.category" placeholder="选择类别" :disabled="isEdit">
            <el-option v-for="c in categories" :key="c.key" :label="c.name" :value="c.key" />
          </el-select>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.title" placeholder="请输入条目名称" />
        </el-form-item>
        <el-form-item label="区域">
          <el-select v-model="form.region" placeholder="全域性内容可不选" clearable :value-on-clear="''">
            <el-option v-for="r in regions" :key="r" :label="r" :value="r" />
          </el-select>
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="form.summary" placeholder="一句话简介（卡片用）" />
        </el-form-item>
        <el-form-item label="正文">
          <el-input v-model="form.content" type="textarea" :rows="4" placeholder="详细介绍正文" />
        </el-form-item>
        <el-form-item label="排序权重">
          <el-input-number v-model="form.sortOrder" :min="0" style="width: 100%;" />
        </el-form-item>
        <template v-if="form.category === 'festival'">
          <el-divider content-position="left">节庆扩展信息</el-divider>
          <el-alert v-if="isEdit" type="info" :closable="false" title="留空的节庆字段会保留原值，本表单不能清空已有详情。" />
          <el-form-item label="节庆时间">
            <el-input v-model="form.festivalDate" placeholder='如"农历正月初一""每年4月"' />
          </el-form-item>
          <el-form-item label="起源渊源">
            <el-input v-model="form.origin" type="textarea" :rows="2" />
          </el-form-item>
          <el-form-item label="习俗活动">
            <el-input v-model="form.customs" type="textarea" :rows="2" />
          </el-form-item>
          <el-form-item label="节庆饮食">
            <el-input v-model="form.food" type="textarea" :rows="2" />
          </el-form-item>
        </template>
      </template>
    </FormDialog>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import api from '../api'
import { deleteContent } from '../utils/deleteContent'
import DataTable from '../components/DataTable.vue'
import FormDialog from '../components/FormDialog.vue'

const regions = ['菏泽', '济宁', '泰安', '聊城', '济南', '德州', '滨州', '淄博', '东营']
// 新增类别时在两端注册表同步登记；当前仅 festival 有完整闭环
const categories = [
  { key: 'festival', name: '民俗节庆' },
  { key: 'craft', name: '非遗工艺' },
  { key: 'literature', name: '民间文学' },
  { key: 'food_opera', name: '饮食戏曲' },
]

const router = useRouter()
const table = ref(null)
let editRequest = 0
const dialogVisible = ref(false)
const isEdit = ref(false)
const current = ref({})
const category = ref('festival')
const status = ref('')

const fetchItems = (page, size, keyword) =>
  api.get('/admin/cultural', { params: { page, size, keyword, category: category.value, status: status.value || undefined } })

const openAdd = () => {
  editRequest++
  isEdit.value = false
  current.value = { category: category.value, sortOrder: 0, status: 'draft', source: 'manual' }
  dialogVisible.value = true
}

const openEdit = async (row) => {
  const request = ++editRequest
  try {
    const view = await api.get(`/admin/cultural/${row.id}`)
    if (request !== editRequest) return
    if (!view?.item || view.item.id !== row.id) throw new Error('条目已变化，请刷新后重试')
    isEdit.value = true
    current.value = { ...view.item }
    if (view.item.category === 'festival') {
      for (const key of festivalFields) current.value[key] = view.detail?.[key] || ''
    }
    dialogVisible.value = true
  } catch (error) {
    if (request === editRequest && !error?.__sjgHandled) ElMessage.error(error?.message || '条目加载失败')
  }
}

const festivalFields = ['festivalDate', 'origin', 'customs', 'food']
const itemFields = ['id', 'category', 'title', 'region', 'summary', 'content', 'sortOrder']
const handleSubmit = async (form) => {
  if (!form.title?.trim() || !form.category) throw new Error('请填写类别和名称')
  if (isEdit.value && current.value.content?.trim() && !form.content?.trim()) {
    throw new Error('正文不能改为空白，请恢复原值或填写更正内容')
  }
  const submitted = itemFields.filter(key => key in form && (
    !isEdit.value || key === 'id' || key === 'category' || form[key] !== current.value[key]
  ))
  const item = Object.fromEntries(submitted.map(key => [key, form[key]]))
  const payload = { item }
  if (!isEdit.value) item.source = 'manual'
  if (item.category === 'festival') {
    const changed = festivalFields.filter(key => form[key] !== current.value[key])
    if (isEdit.value && changed.some(key => current.value[key]?.trim() && !form[key]?.trim())) {
      throw new Error('不能清空已有节庆详情，请恢复原值或填写更正内容')
    }
    const detail = Object.fromEntries(changed.filter(key => form[key]?.trim()).map(key => [key, form[key]]))
    if (Object.keys(detail).length) payload.festivalDetail = detail
  }
  if (isEdit.value) await api.put(`/admin/cultural/${form.id}`, payload)
  else await api.post('/admin/cultural', payload)
  ElMessage.success('已保存，待审核发布')
}

const openReview = row => router.push({
  path: '/content-governance',
  query: { tab: 'reviews', entityType: 'cultural_item', entityId: String(row.id) },
})

const withdraw = async row => {
  if (row.status !== 'published') return
  try {
    await ElMessageBox.confirm(`下架「${row.title}」后，公开端将停止展示。内容保留为草稿，重新审核发布后可恢复。`,
      '确认下架', { type: 'warning', confirmButtonText: '确认下架', cancelButtonText: '取消' })
    await api.put(`/admin/cultural/${row.id}/status`, { status: 'draft' })
    ElMessage.success('已下架，待重新审核')
    await table.value?.fetch()
  } catch (error) {
    if (error === 'cancel' || error === 'close' || error?.__sjgHandled) return
    ElMessage.error(error?.message || '下架结果未确认，请刷新列表核对')
  }
}

const handleDelete = row => deleteContent('cultural', row, table)

</script>

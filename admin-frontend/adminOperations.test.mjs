import test from 'node:test'
import assert from 'node:assert/strict'
import { setupPage, settle, testRoute } from '../display-v2/tests/helpers/componentSetup.js'

const base = '../../admin-frontend/src/'
const messages = { success() {}, warning() {}, error() {} }
function pending() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}

test('表格只有收到业务动作时才显示对应入口，确认由业务页负责', async t => {
  const page = await setupPage(base + 'components/DataTable.vue', {}, { fetchFn: async () => ({ records: [] }) })
  t.after(page.dispose)
  await page.ready
  for (const action of ['onAdd', 'onEdit', 'onImport', 'onDelete']) {
    assert.match(page.template, new RegExp('v-if="' + action + '(?: |")'))
  }
  assert.match(page.template, /v-if="onEdit \|\| onDelete \|\| \$slots.actions"/)
  assert.doesNotMatch(page.template, /el-popconfirm/)
})

test('列表只接受最后一次结果，忽略迟到的错误、过期结束信号和销毁后的响应', async t => {
  const requests = []
  const page = await setupPage(base + 'components/DataTable.vue', {}, {
    fetchFn(page, size, keyword) {
      const request = pending()
      requests.push({ ...request, page, size, keyword })
      return request.promise
    },
  })
  t.after(page.dispose)
  const state = page.state
  state.page.value = 5
  state.keyword.value = '济南'
  const older = state.search()
  const latest = state.fetch()
  assert.equal(requests[1].page, 1)
  requests[0].resolve({ records: [{ id: 1 }], total: 1 })
  await page.ready
  assert.equal(state.loading.value, true)
  requests[2].resolve({ records: [{ id: 3 }], total: 1 })
  await latest
  requests[1].reject(new Error('过期'))
  await older
  assert.equal(state.data.value[0].id, 3)
  assert.equal(state.error.value, '')
  const last = state.fetch()
  page.dispose()
  requests[3].resolve({ records: [{ id: 4 }], total: 1 })
  await last
  assert.equal(state.data.value[0].id, 3)
})

test('双击删除只发起一次业务确认，确认结束后才能再次操作', async t => {
  const wait = pending()
  let deletes = 0
  const page = await setupPage(base + 'components/DataTable.vue', {}, { fetchFn: async () => ({ records: [] }) })
  t.after(page.dispose)
  await page.ready
  const remove = async () => { deletes++; await wait.promise }
  const first = page.state.runAction(remove, { id: 41 })
  await page.state.runAction(remove, { id: 41 })
  assert.equal(deletes, 1)
  wait.resolve()
  await first
  await page.state.runAction(remove, { id: 41 })
  assert.equal(deletes, 2)
})

test('保存失败保留表单，快速重复提交只写一次', async t => {
  let saves = 0
  const wait = pending()
  const page = await setupPage(base + 'components/FormDialog.vue', {}, {
    visible: true, initialData: { title: '未丢失的表单' }, submitFn: () => { saves++; return wait.promise },
  })
  t.after(page.dispose)
  const one = page.state.submit()
  const two = page.state.submit()
  wait.reject(new Error('系统暂时不可用'))
  await Promise.allSettled([one, two])
  assert.equal(saves, 1)
  assert.equal(page.state.form.value.title, '未丢失的表单')
  assert.equal(page.state.loading.value, false)
  assert.deepEqual(page.events, [])
  assert.match(page.state.submitError.value, /系统暂时不可用/)
})

test('文化页先发的编辑请求不能覆盖后选的条目，取消下架不写入，审核链接携带当前实体', async t => {
  const route = testRoute('/cultural')
  const first = pending()
  const second = pending()
  const writes = []
  const page = await setupPage(base + 'views/CulturalList.vue', {
    api: { get: url => url.endsWith('41') ? first.promise : second.promise, put: (...args) => writes.push(args) },
    useRouter: () => route.router, ElMessage: messages, ElMessageBox: { confirm: async () => { throw 'cancel' } },
  })
  t.after(page.dispose)
  const state = page.state
  state.table.value = { fetch: async () => {} }
  const old = state.openEdit({ id: 41 })
  const current = state.openEdit({ id: 42 })
  second.resolve({ item: { id: 42, category: 'craft', title: '当前' } })
  await current
  first.resolve({ item: { id: 41, category: 'craft', title: '较早' } })
  await old
  assert.equal(state.current.value.id, 42)
  await state.handleSubmit({ ...state.current.value, title: '改名' })
  assert.deepEqual(writes, [['/admin/cultural/42', { item: { id: 42, category: 'craft', title: '改名' } }]])
  const row = { id: 42, title: '改名', status: 'published' }
  await state.withdraw(row)
  assert.equal(writes.length, 1)
  await state.openReview(row)
  assert.deepEqual(route.destinations[0], { path: '/content-governance',
    query: { tab: 'reviews', entityType: 'cultural_item', entityId: '42' } })
  assert.doesNotMatch(page.template, /handleStatus\(row, 'published'\)/)
})

test('审核深链接只展示目标条目，通过后仍能继续发布，来源关联自动填入实体', async t => {
  const navigation = testRoute('/content-governance', { tab: 'reviews', entityType: 'cultural_item', entityId: '41' })
  const target = { id: 7, entityId: 41, entityType: 'cultural_item', status: 'needs_review' }
  const calls = []
  const page = await setupPage(base + 'views/ContentGovernance.vue', {
    useRoute: () => navigation.route, useRouter: () => navigation.router,
    ElMessage: messages, ElMessageBox: { prompt: async () => ({ value: '已核对' }) },
    api: {
      async get(url) {
        if (url === '/admin/content-reviews/cultural_item/41') return { ...target }
        if (url === '/admin/cultural/41') return { item: { id: 41, title: '木版年画' } }
        if (url === '/admin/source-links/cultural_item/41') return []
        return { records: [], total: 0 }
      },
      async put(url, body) { calls.push([url, body.status]); target.status = body.status; return { ...target } },
    },
  })
  t.after(page.dispose)
  await page.ready
  const state = page.state
  assert.equal(state.activeTab.value, 'reviews')
  assert.equal(state.reviews.value[0].id, 7)
  assert.equal(state.linkForm.entityType, 'cultural_item')
  assert.equal(state.linkForm.entityId, 41)
  await state.transitionReview(state.reviews.value[0])
  assert.equal(state.reviews.value[0].status, 'approved')
  await state.transitionReview(state.reviews.value[0])
  assert.equal(state.reviews.value[0].status, 'published')
  assert.deepEqual(calls, [['/admin/content-reviews/cultural_item/41', 'approved'],
    ['/admin/content-reviews/cultural_item/41', 'published']])
  await state.showAllReviews()
  await settle()
  assert.equal(state.reviewTarget.value, null)
})

test('来源选择支持在全库搜索，迟到的请求不会覆盖新结果', async t => {
  const navigation = testRoute('/content-governance')
  const slower = pending()
  const page = await setupPage(base + 'views/ContentGovernance.vue', {
    useRoute: () => navigation.route, useRouter: () => navigation.router,
    api: { async get(url, config) {
      if (config?.params?.keyword === '旧') return slower.promise
      if (config?.params?.keyword === '卷宗一') return { records: [{ id: 107, title: '卷宗一' }], total: 1 }
      return { records: [], total: 0 }
    } },
  })
  t.after(page.dispose)
  await page.ready
  const old = page.state.loadSourceOptions('旧')
  await page.state.loadSourceOptions('卷宗一')
  slower.resolve({ records: [{ id: 1, title: '旧' }], total: 1 })
  await old
  assert.equal(page.state.sourceOptions.value[0]?.id, 107)
  assert.match(page.template, /:remote-method="loadSourceOptions"/)
})

test('编辑只提交变动的公共字段，保护并发补充的简介和媒体，节庆不能静默清空', async t => {
  const writes = []
  const page = await setupPage(base + 'views/CulturalList.vue', {
    api: {
      get: async () => ({ item: { id: 51, category: 'festival', title: '节庆', summary: '已登记', content: '本文', region: '济南', imageUrl: '已有图片' },
        detail: { customs: '赛龙舟', food: '粽子' } }),
      put: (...args) => writes.push(args),
    },
    useRouter: () => ({}), ElMessage: messages,
  })
  t.after(page.dispose)
  await page.state.openEdit({ id: 51 })
  const original = page.state.current.value
  await assert.rejects(page.state.handleSubmit({ ...original, food: '   ' }), /清空/)
  await page.state.handleSubmit({ ...original, region: '', title: '改名', customs: '赛龙舟与祭礼' })
  assert.deepEqual(writes, [['/admin/cultural/51', {
    item: { id: 51, category: 'festival', title: '改名', region: '' }, festivalDetail: { customs: '赛龙舟与祭礼' },
  }]])
})

test('账户页不发起自禁用，取消不写入，切换状态筛选回到第一页', async t => {
  const writes = []
  let confirms = 0
  let searches = 0
  const page = await setupPage(base + 'views/UserList.vue', {
    localStorage: { getItem: () => 'editor' },
    api: { put: async path => writes.push(path) },
    ElMessage: messages, ElMessageBox: { confirm: async () => { confirms++; throw 'cancel' } },
  })
  t.after(page.dispose)
  page.state.table.value = { search: () => { searches++ } }
  await page.state.changeStatus({ id: 1, username: 'editor' }, 'disable')
  await page.state.changeStatus({ id: 2, username: 'reader' }, 'disable')
  page.state.handleTabChange()
  assert.equal(confirms, 1)
  assert.equal(searches, 1)
  assert.deepEqual(writes, [])
})

test('任务列表拒绝直接删除已发布记录，取消下架与删除不写入', async t => {
  let writes = 0
  let confirms = 0
  const page = await setupPage(base + 'views/LearningTaskList.vue', {
    api: { delete: () => { writes++ }, put: () => { writes++ } },
    ElMessage: messages, ElMessageBox: { confirm: async () => { confirms++; throw 'cancel' } },
  })
  t.after(page.dispose)
  const row = { id: 6, status: 'published', title: '一城一课' }
  await page.state.handleDelete(row)
  await page.state.changeStatus(row, 'archived')
  await page.state.handleDelete({ ...row, status: 'draft' })
  assert.equal(confirms, 2)
  assert.equal(writes, 0)
  assert.equal(page.state.operationError.value, '')
})

test('已送审的内容原样打开并保存，不发送无效修改请求', async t => {
  let writes = 0
  const page = await setupPage(base + 'components/FormDialog.vue', {}, {
    visible: true, reviewRequired: true, isEdit: true,
    initialData: { title: '原题', imageUrlArray: ['a.png'] }, submitFn: async () => { writes++ },
  })
  t.after(page.dispose)
  await page.state.submit()
  assert.equal(writes, 0)
  assert.match(page.state.submitError.value, /未修改|没有修改|没有变化/)
  page.state.form.value.title = '改题'
  await page.state.submit()
  assert.equal(writes, 1)
})

test('导入只使用当前选中的文件，成功后连点或重新打开都不会重复导入', async t => {
  const pendingUpload = pending()
  const names = []
  const page = await setupPage(base + 'components/ImportDialog.vue', {}, {
    visible: true, uploadFn: async data => {
      names.push(data.get('file').name)
      return pendingUpload.promise
    },
  })
  t.after(page.dispose)
  const file = { raw: new File(['data'], '诗词.xls') }
  page.state.handleChange(file)
  const first = page.state.upload()
  const second = page.state.upload()
  pendingUpload.resolve({ success: true, message: '导入成功' })
  await Promise.all([first, second])
  await page.state.upload()
  assert.deepEqual(names, ['诗词.xls'])
  assert.deepEqual(page.events, [['success']])
  assert.equal(page.state.file.value, null)
  page.state.handleChange(file)
  page.state.reset()
  await page.state.upload()
  assert.deepEqual(names, ['诗词.xls'])
  assert.equal(page.state.result.value, null)
})

test('导入失败不发成功事件，结果不确定时先核对列表', async t => {
  const page = await setupPage(base + 'components/ImportDialog.vue', {}, {
    visible: true, uploadFn: async () => { throw new Error('连接已断开') },
  })
  t.after(page.dispose)
  page.state.handleChange({ raw: new File(['data'], '诗词.xlsx') })
  await page.state.upload()
  assert.equal(page.state.result.value.success, false)
  assert.match(page.state.result.value.message, /核对/)
  assert.deepEqual(page.events, [])
  assert.equal(page.state.file.value, null)
})

test('复制或删除结果不明时重新读取任务列表，重试入口不会重放写操作', async t => {
  let reads = 0, writes = 0
  const fail = async () => { writes++; throw new Error('未收到响应') }
  const page = await setupPage(base + 'views/LearningTaskList.vue', {
    api: { post: fail, put: fail, delete: fail },
    ElMessage: messages, ElMessageBox: { confirm: async () => {} },
  })
  t.after(page.dispose)
  page.state.table.value = { fetch: async () => { reads++ } }
  const draft = { id: 6, title: '样本', status: 'draft' }
  await page.state.copyTask(draft)
  await page.state.retryOperation()
  await page.state.changeStatus(draft, 'published')
  await page.state.retryOperation()
  await page.state.handleDelete(draft)
  await page.state.retryOperation()
  assert.equal(reads, 3)
  assert.equal(writes, 3)
})

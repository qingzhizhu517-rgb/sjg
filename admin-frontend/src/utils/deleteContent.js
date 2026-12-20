import { ElMessage, ElMessageBox } from 'element-plus'
import api from '../api'

// 影响说明随业务对象变化。表格只负责触发操作和防止连点。
const policies = {
  poets: ['诗人', '名下全部诗词、赏析、事件关联和人物关系将一并删除，其他诗人和事件保留。'],
  poems: ['诗词', '关联赏析和诗词与事件的关联将一并删除，事件保留。'],
  spots: ['景点', '关联诗词将解除与该景点的关联，诗词本身保留。'],
  events: ['事件', '事件将从时间线移除，并解除与诗词的关联，诗词保留。'],
  cultural: ['文化条目', '该条目的扩展信息将一并删除，图片和视频文件保留。'],
}

export async function deleteContent(resource, row, table) {
  const [label, impact] = policies[resource]
  try {
    await ElMessageBox.confirm(
      `确定永久删除${label}「${row.name || row.title}」(#${row.id})？${impact}相关审核记录和来源关联也将删除，共用文献保留。此操作无法撤销。`,
      '确认删除',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' },
    )
    await api.delete(`/admin/${resource}/${row.id}`)
    ElMessage.success('删除成功')
    await table.value?.fetch()
  } catch (error) {
    if (error === 'cancel' || error === 'close' || error?.__sjgHandled) return
    ElMessage.error(error?.message || '删除结果未确认，请刷新列表核对')
  }
}

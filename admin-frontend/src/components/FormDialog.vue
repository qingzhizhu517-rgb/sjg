<template>
  <el-dialog
    :model-value="visible"
    :title="isEdit ? '编辑' : '新增'"
    @close="$emit('close')"
    width="620px"
    class="traditional-dialog"
    :close-on-click-modal="false"
    :show-close="!loading"
    :close-on-press-escape="!loading"
  >
    <el-alert v-if="reviewRequired && isEdit" type="warning" :closable="false" show-icon
      title="保存后需要重新审核。已发布内容将暂时从公开端下线。" />
    <el-alert v-if="submitError" type="error" :closable="false" role="alert" :title="submitError" />
    <el-form :model="form" :disabled="loading" label-width="100px" class="traditional-form">
      <slot :form="form" />
    </el-form>
    <template #footer>
      <el-button class="btn-outline" :disabled="loading" @click="$emit('close')">取消</el-button>
      <el-button class="btn-zhu" type="primary" :loading="loading" @click="submit">{{ reviewRequired ? '保存并送审' : '确定' }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, toRaw, watch } from 'vue'

const props = defineProps({
  visible: Boolean,
  isEdit: Boolean,
  reviewRequired: Boolean,
  initialData: { type: Object, default: () => ({}) },
  submitFn: Function,
})
const emit = defineEmits(['close', 'success'])

const form = ref({})
const loading = ref(false)
const submitError = ref('')
let initialValues = ''

watch(() => props.visible, (visible) => {
  if (!visible) return
  form.value = structuredClone(toRaw(props.initialData))
  initialValues = JSON.stringify(form.value)
  submitError.value = ''
}, { immediate: true })

const submit = async () => {
  if (loading.value) return
  if (props.isEdit && initialValues === JSON.stringify(form.value)) {
    submitError.value = props.reviewRequired ? '内容没有变化，无需重新送审' : '内容没有变化，无需保存'
    return
  }
  loading.value = true
  submitError.value = ''
  try {
    await props.submitFn(form.value)
    emit('success')
    emit('close')
  } catch (error) {
    submitError.value = error?.response?.data?.message || error?.message || '保存失败，请核对内容后重试'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.traditional-dialog :deep(.el-dialog) {
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-light);
  overflow: hidden;
}

.traditional-dialog :deep(.el-dialog__header) {
  padding: 20px 24px;
  margin: 0;
  border-bottom: 1px solid var(--border-light);
  background: #FAF6EF;
}

.traditional-dialog :deep(.el-dialog__title) {
  font-family: var(--font-display);
  font-size: 18px;
  color: var(--color-mo);
  letter-spacing: 2px;
}

.traditional-dialog :deep(.el-dialog__body) {
  padding: 24px;
  max-height: 60vh;
  overflow-y: auto;
}

.traditional-dialog :deep(.el-dialog__footer) {
  padding: 16px 24px;
  border-top: 1px solid var(--border-light);
  background: #FAF6EF;
}

.traditional-form :deep(.el-form-item__label) {
  font-family: var(--font-body);
  color: var(--text-secondary);
  font-size: 14px;
}

.traditional-form :deep(.el-input__wrapper) {
  border-radius: var(--radius-sm);
  font-family: var(--font-body);
}

.traditional-form :deep(.el-input__wrapper:hover) {
  box-shadow: 0 0 0 1px var(--color-jin) inset;
}

.traditional-form :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1px var(--color-zhu) inset;
}

.traditional-form :deep(.el-textarea__inner) {
  font-family: var(--font-body);
  border-radius: var(--radius-sm);
}

.traditional-form :deep(.el-textarea__inner:focus) {
  box-shadow: 0 0 0 1px var(--color-zhu) inset;
}

.traditional-form :deep(.el-select) {
  width: 100%;
}
</style>

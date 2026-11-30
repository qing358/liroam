<script setup lang="ts">
import { destinationFrom, type Destination } from '~/services/destinations'
import { suggestDestinations } from '~/utils/destination-suggest'

// 目的地搜索：输入时在已加载的列表里联想（上下键选择、回车进入），没选中联想项时回车走 /esim?q= 全量搜索。
// autocomplete 模式：输入框文字即关键词，选联想项由 onSelect 跳转，不会把代码写回输入框
const props = withDefaults(defineProps<{
  destinations: Destination[]
  initial?: string
  loading?: boolean
}>(), { initial: '', loading: false })
const emit = defineEmits<{ search: [q: string] }>()

const keyword = ref(props.initial)
watch(() => props.initial, (v) => { keyword.value = v })

const suggestions = computed(() => suggestDestinations(props.destinations, keyword.value)
  .map((d) => ({
    label: d.nameZh,
    description: destinationFrom(d),
    onSelect: () => { navigateTo(`/esim/${d.code.toLowerCase()}`) },
  })))

// 组合框展开时回车会被吞掉（不触发表单提交）；没有高亮的联想项时由这里接手走全量搜索，输入法组字中的回车不算
const highlighted = ref(false)
const submit = () => emit('search', keyword.value.trim())
function onEnter(event: KeyboardEvent) {
  if (event.isComposing || (highlighted.value && suggestions.value.length)) return
  event.preventDefault()
  event.stopPropagation()
  submit()
}
</script>

<template>
  <form class="lr-search" role="search" @submit.prevent="submit" @keydown.enter.capture="onEnter">
    <UInputMenu
      :model-value="keyword as never"
      mode="autocomplete"
      :items="suggestions"
      ignore-filter
      variant="none"
      size="md"
      icon="i-lucide-search"
      placeholder="搜索国家或地区"
      class="lr-search-input"
      :ui="{ trailing: 'hidden' }"
      :loading="loading"
      aria-label="搜索目的地"
      @update:model-value="keyword = String($event ?? '')"
      @highlight="highlighted = !!$event"
    >
      <template #empty>
        没有直接匹配，回车搜索更多
      </template>
    </UInputMenu>
    <UButton type="submit" size="md" label="搜索" class="lr-search-btn max-md:hidden" :loading="loading" />
  </form>
</template>

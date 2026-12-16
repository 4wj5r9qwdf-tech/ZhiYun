// 品牌选择沿用当前页面的业务权限，三个入口共用只返回编码、名称和状态的接口。
import { ref } from 'vue'
import message from 'ant-design-vue/es/message'
import { foundationError, foundationRequest } from './foundation'

export type BrandOption = { value: string; code: string; label: string; status: string }

export function useBrandOptions() {
  const brandOptions = ref<BrandOption[]>([])
  async function loadBrandOptions() {
    try {
      brandOptions.value = await foundationRequest<BrandOption[]>('get', '/order/brands/options')
    } catch (error) {
      message.error('品牌选项加载失败：' + foundationError(error))
    }
  }
  return { brandOptions, loadBrandOptions }
}

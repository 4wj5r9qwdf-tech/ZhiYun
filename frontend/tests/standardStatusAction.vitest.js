/*
 * 功能目的：回归公共启停开关从等待确认到请求结束的加载反馈。
 * 实现方法：挂载实际开关，控制确认结果和保存时机，检查原状态、取消与重复提交。
 * 依赖：StandardStatusAction.vue、statusConfirmation.ts、Vitest。
 */
import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, h, ref } from 'vue'
import { afterEach, expect, test, vi } from 'vitest'
import Modal from 'ant-design-vue/es/modal'
import StandardStatusAction from '../src/components/StandardStatusAction.vue'
import { confirmStatusChange } from '../src/utils/statusConfirmation'

afterEach(() => vi.restoreAllMocks())

test('启停开关等待确认和请求期间加载，取消不提交，其余开关保持独立', async () => {
  let finish
  const request = vi.fn(() => new Promise(resolve => { finish = resolve }))
  const confirm = vi.spyOn(Modal, 'confirm').mockReturnValue({ destroy: vi.fn(), update: vi.fn() })
  const page = defineComponent({
    setup() {
      const enabled = ref(true)
      return () => [
        h(StandardStatusAction, {
          checked: enabled.value,
          'aria-label': '档案甲状态',
          changeStatus: checked => confirmStatusChange({
            title: '确认变更状态',
            async onOk() {
              await request(checked)
              enabled.value = checked
            },
          }),
        }),
        h(StandardStatusAction, { checked: true, 'aria-label': '档案乙状态' }),
      ]
    },
  })
  const wrapper = mount(page)
  try {
    const first = wrapper.get('[aria-label="档案甲状态"]')
    const second = wrapper.get('[aria-label="档案乙状态"]')
    await first.trigger('click')
    expect(first.attributes('aria-busy')).toBe('true')
    expect(first.classes()).toContain('ant-switch-loading')
    expect(first.attributes('aria-checked')).toBe('true')
    expect(second.attributes('aria-busy')).toBeUndefined()
    expect(request).not.toHaveBeenCalled()
    await first.trigger('click')
    expect(confirm).toHaveBeenCalledOnce()
    confirm.mock.calls[0][0].onCancel()
    await flushPromises()
    expect(first.attributes('aria-busy')).toBeUndefined()
    expect(first.attributes('aria-checked')).toBe('true')

    await first.trigger('click')
    const task = confirm.mock.calls[1][0].onOk()
    expect(request).toHaveBeenCalledExactlyOnceWith(false)
    expect(first.attributes('aria-busy')).toBe('true')
    expect(first.attributes('aria-checked')).toBe('true')
    confirm.mock.calls[1][0].onCancel()
    await flushPromises()
    expect(first.attributes('aria-busy')).toBe('true')
    finish()
    await task
    await flushPromises()
    expect(first.attributes('aria-busy')).toBeUndefined()
    expect(first.attributes('aria-checked')).toBe('false')
  } finally {
    wrapper.unmount()
  }
})

test('失败后仍可在确认窗口重试，关闭窗口解除等待', async () => {
  const confirm = vi.spyOn(Modal, 'confirm').mockReturnValue({ destroy: vi.fn(), update: vi.fn() })
  const onOk = vi.fn().mockRejectedValueOnce(new Error('网络异常')).mockResolvedValueOnce(undefined)
  const wrapper = mount(StandardStatusAction, {
    props: { checked: true, changeStatus: () => confirmStatusChange({ title: '停用档案', onOk }) },
  })
  try {
    const trigger = wrapper.get('[role="switch"]')
    await trigger.trigger('click')
    const dialog = confirm.mock.calls[0][0]
    await expect(dialog.onOk()).rejects.toThrow('网络异常')
    expect(trigger.attributes('aria-busy')).toBe('true')
    await dialog.onOk()
    await flushPromises()
    expect(onOk).toHaveBeenCalledTimes(2)
    expect(trigger.attributes('aria-busy')).toBeUndefined()

    await trigger.trigger('click')
    confirm.mock.calls[1][0].afterClose()
    await flushPromises()
    expect(trigger.attributes('aria-busy')).toBeUndefined()
  } finally {
    wrapper.unmount()
  }
})

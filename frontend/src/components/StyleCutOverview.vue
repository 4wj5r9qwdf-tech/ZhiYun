<!--
文件版本：1.0.0
文件用途：款式裁剪构成总览。
功能目的：在构成单及工艺方案中以相同方式核对已保存的裁剪类型、部件、分包与用片量。
设计思路：只读展示传入的单据，业务操作由来源页面按权限提供。
实现方法：按裁剪类型分组，独立分包不占合包序号，内容单独滚动。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/utils/styleCutStructure.ts、frontend/src/views/StyleCutStructureManage.vue、frontend/src/views/StyleProcessPlanManage.vue。
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：JY，Codex 辅助，2026-12-15。测试见款式工艺方案功能任务。
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
既有文件头记录（仅供追溯）
-->
<!--
文件用途：款式裁剪构成总览。
功能目的：在构成单及工艺方案中以相同方式核对已保存的裁剪类型、部件、分包与用片量。
设计思路：只读展示传入的单据，业务操作由来源页面按权限提供。
实现方法：按裁剪类型分组，独立分包不占合包序号，内容单独滚动。
依赖与引用：frontend/src/utils/styleCutStructure.ts、frontend/src/views/StyleCutStructureManage.vue、frontend/src/views/StyleProcessPlanManage.vue。
维护责任：JY，Codex 辅助，2026-12-15。测试见款式工艺方案功能任务。
-->
<script setup lang="ts">
import { computed } from 'vue'
import { defaultPackageName, type BundleRow, type Structure } from '../utils/styleCutStructure'

const props = defineProps<{ snapshot?: Structure; busy?: boolean }>()
const open = defineModel<boolean>('open', { required: true })

const overviewGroups = computed(() => {
  const result = new Map<string, { id: string; name: string; parts: { id: string; name: string; bundles: Array<BundleRow & { displayName: string }> }[] }>()
  for (const part of props.snapshot?.parts || []) for (const type of part.cutTypes) {
    const id = type.cutTypeId || type.id || type.localKey || ''
    if (!result.has(id)) result.set(id, { id, name: type.name || '未命名类型', parts: [] })
    // 合包的默认名称按合包顺序编号，与编辑器中的输入框提示一致。
    let packageNumber = 0
    const bundles = type.bundles.map(bundle => {
      if (bundle.pieces.length === 1) return { ...bundle, displayName: '独立分包' }
      packageNumber++
      return { ...bundle, displayName: bundle.name || defaultPackageName(part.name, packageNumber) }
    })
    result.get(id)!.parts.push({ id: part.id || part.localKey || part.componentId || '', name: part.name || '未命名部件', bundles })
  }
  return [...result.values()]
})

</script>

<template>
  <a-modal v-model:open="open" title="款式裁剪构成总览" centered wrap-class-name="cut-overview-modal"
    :mask-closable="false" :keyboard="false"
    :width="'min(1200px, 94vw)'" :footer="null" :body-style="{padding:'0'}">
    <div v-if="snapshot" class="snapshot-view">
      <div class="snapshot-content">
        <div class="snapshot-hero">
          <div>
            <span>款式裁剪构成</span>
            <h2>{{ snapshot.style.styleCode }} · {{ snapshot.style.styleName }}</h2>
            <p>构成单号 {{ snapshot.documentCode || '—' }}
              <a-tag class="snapshot-status" :color="snapshot.documentStatus==='approved' ? 'green' : 'default'">{{ snapshot.documentStatus==='approved' ? '已审核' : '草稿' }}</a-tag>
              <template v-if="snapshot.remark"> · {{ snapshot.remark }}</template>
            </p>
          </div>
          <div class="snapshot-total"><strong>{{ overviewGroups.length }}</strong><span>种裁剪类型</span></div>
        </div>
        <div class="snapshot-groups">
          <a-empty v-if="!overviewGroups.length" description="该款式暂无裁剪构成" />
          <section v-for="(type,typeIndex) in overviewGroups" :key="type.id" class="snapshot-type">
            <div class="snapshot-type-header">
              <div><span class="snapshot-number">{{ String(typeIndex+1).padStart(2,'0') }}</span><strong>{{ type.name }}</strong></div>
              <small>{{ type.parts.length }} 个部件</small>
            </div>
            <div class="snapshot-parts">
              <article v-for="part in type.parts" :key="part.id" class="snapshot-part">
                <div class="snapshot-part-header"><strong>{{ part.name }}</strong><span>{{ part.bundles.length }} 个裁片包</span></div>
                <div class="snapshot-bundles">
                  <div v-for="(bundle,bundleIndex) in part.bundles" :key="bundle.id||bundle.localKey||bundleIndex" class="snapshot-bundle">
                    <div class="snapshot-bundle-title"><span>{{ bundle.displayName }}</span><small>{{ bundle.pieces.length }} 种裁片</small></div>
                    <div class="snapshot-pieces">
                      <span v-for="piece in bundle.pieces" :key="piece.id||piece.localKey||piece.pieceId" class="snapshot-piece">
                        {{ piece.name || '未命名裁片' }} <small>× {{ piece.quantity }} 片/件</small>
                      </span>
                    </div>
                  </div>
                </div>
              </article>
            </div>
          </section>
        </div>
      </div>
      <div class="snapshot-footer"><a-space>
        <a-button :disabled="busy" @click="open=false">关闭</a-button>
        <slot />
      </a-space></div>
    </div>
  </a-modal>
</template>

<style scoped>
/* 总览只滚动内容，弹窗标题和底部操作始终留在浏览器可见范围。 */
:global(.cut-overview-modal){overflow:hidden}
:global(.cut-overview-modal .ant-modal){top:0;padding-bottom:0;max-width:calc(100vw - 24px)}
:global(.cut-overview-modal .ant-modal-content){display:flex;flex-direction:column;max-height:calc(100dvh - 24px);overflow:hidden}
:global(.cut-overview-modal .ant-modal-header){flex:none}
:global(.cut-overview-modal .ant-modal-body){display:flex;flex-direction:column;min-height:0;overflow:hidden}
.snapshot-hero .snapshot-status{color:#344054}
.snapshot-hero .snapshot-status.ant-tag-green{color:#237804}
.snapshot-view{background:#f5f7fb;display:flex;flex-direction:column;flex:1;min-height:0}
.snapshot-hero{display:flex;justify-content:space-between;gap:20px;align-items:center;padding:22px 26px;color:#fff;background:linear-gradient(120deg,#203d79,#3973c7)}
.snapshot-hero span,.snapshot-hero p{color:#dbe8ff;font-size:12px}
.snapshot-hero h2{color:#fff;font-size:20px;margin:5px 0}
.snapshot-hero p{margin:0;white-space:pre-wrap;overflow-wrap:anywhere}
.snapshot-total{display:flex;flex-direction:column;align-items:center;min-width:72px}
.snapshot-total strong{font-size:26px}
.snapshot-content{flex:1;min-height:0;overflow:auto;overscroll-behavior:contain}
.snapshot-groups{padding:18px 22px}
.snapshot-type{background:#fff;border:1px solid #e4eaf3;border-radius:10px;margin-bottom:14px;overflow:hidden}
.snapshot-type-header,.snapshot-part-header,.snapshot-bundle-title{display:flex;align-items:center;justify-content:space-between;gap:10px}
.snapshot-type-header{padding:12px 16px;background:#f2f6fd}
.snapshot-type-header>div{display:flex;align-items:center;gap:10px}
.snapshot-type-header small,.snapshot-part-header span,.snapshot-bundle-title small{color:#8794a8;font-size:12px}
.snapshot-number{background:#dce9ff;color:#3269bc;border-radius:6px;padding:3px 7px}
.snapshot-parts{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(320px,100%),1fr));gap:10px;padding:12px}
.snapshot-part{border:1px solid #e8edf5;border-radius:8px;padding:12px;min-width:0}
.snapshot-part-header{margin-bottom:10px}
.snapshot-bundles{display:flex;flex-wrap:wrap;gap:8px}
.snapshot-bundle{flex:1 1 180px;background:#f8faff;border:1px solid #e1eaf8;border-radius:7px;padding:8px;min-width:0}
.snapshot-bundle-title{font-size:12px;color:#43608b;margin-bottom:7px}
.snapshot-pieces{display:flex;flex-wrap:wrap;gap:5px}
.snapshot-piece{display:inline-flex;align-items:center;gap:5px;max-width:100%;padding:4px 7px;border:1px solid #d9e7fc;border-radius:5px;background:#fff;color:#30465f;overflow-wrap:anywhere}
.snapshot-piece small{color:#8794a8;white-space:nowrap}
.snapshot-footer{flex:none;display:flex;justify-content:flex-end;padding:12px 22px;background:#fff;border-top:1px solid #e7ebf2}
</style>

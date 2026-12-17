/*
 * 文件版本：1.0.0
 * 文件用途：验证按条编排时面料归属、批量松布范围、可引用范围及旧备份兼容。
 * 功能目的：验证按条编排时面料归属、批量松布范围、可引用范围及旧备份兼容
 * 设计思路：使用相同物料不同颜色和新旧标识测边界。依赖 styleRequirements.ts。
 * 实现方法：使用相同物料不同颜色和新旧标识测边界。依赖 styleRequirements.ts。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：Docs/规范/开发规范.md
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：待确认
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
// 文件用途：验证按条编排时面料归属、批量松布范围、可引用范围及旧备份兼容。
// 实现方法：使用相同物料不同颜色和新旧标识测边界。依赖 frontend/src/utils/styleRequirements.ts。
// 维护责任 JY，Codex 辅助，2026-12-15。测试见款式工艺要求任务。
import { describe,it,expect } from 'vitest'
import { readDraft,readEntry,entryProblem,newEntry,materialOwners,canUseEntry,controlLabel,fabricBatchPreview,firstPieceTrialLabel,sewingInspectionLabel,sewingInspectionTargetLabel } from '../src/utils/styleRequirements'
const gray={key:'F:1::1',materialName:'面布',color:'灰色'}
const blue={...gray,key:'F:1::2',color:'蓝色'}
const control={...newEntry('a'),type:'fabric',title:'面布静置',state:'required',hours:'24',materials:[gray,blue]}
describe('按条维护款式工艺要求',()=>{
  it('缝制巡检校验次数和对象，作为任务级要求随版本引用',()=>{
    const rule={minDaily:2,targets:['operation','garment']}
    const row={...newEntry('inspection'),type:'sewing_inspection',title:'每日缝制巡检',sewingInspection:rule}
    expect(entryProblem(row,[],true)).toBe('')
    expect(sewingInspectionLabel(row)).toBe('每日至少巡检 2 次')
    expect(sewingInspectionTargetLabel(row)).toBe('工序在制品、成衣')
    for (const minDaily of [undefined,0,-1,1.5,2147483648]) {
      expect(entryProblem({...row,sewingInspection:{...rule,minDaily}},[])).toBeTruthy()
    }
    expect(entryProblem({...row,sewingInspection:{...rule,targets:[]}},[])).toBe('请选择巡检对象')
    expect(canUseEntry(row,'sew')).toBe(false)
  })
  it('首件确认支持多件、校验正整数，并且不进入任何工序的可选范围',()=>{
    const row={...newEntry('first'),type:'first_piece',title:'缝制首件确认',trialQuantity:5}
    expect(entryProblem(row,[],true)).toBe('')
    expect(firstPieceTrialLabel(row)).toBe('整单 · 每组试做 5 件')
    expect(firstPieceTrialLabel({...row,trialDimensions:['size','po','color']})).toBe('各组分别确认 · 按PO + 颜色 + 尺码 · 每个组合试做 5 件')
    expect(firstPieceTrialLabel({...row,trialGroupMode:'shared',trialDimensions:[]})).toBe('整单 · 代表组试做 5 件')
    expect(firstPieceTrialLabel({...row,trialGroupMode:'shared',trialDimensions:['color']})).toBe('指定一组代表确认 · 按颜色 · 每个组合试做 5 件')
    for (const trialQuantity of [0,-2,1.5,2147483648,undefined]) {
      expect(entryProblem({...row,trialQuantity},[])).toBeTruthy()
    }
    for (const action of [undefined,'sew','relax','spread']) expect(canUseEntry(row,action)).toBe(false)
  })
  it('批量设置只预览勾选的松布控制，普通提示、未选行及同值行不改动',()=>{
    const other={...control,key:'b',materials:[{...gray,key:'F:2::1'}],state:'pending',hours:null}
    const hidden={...other,key:'c'}
    const rows=[control,newEntry('note'),other,hidden]
    const before=JSON.stringify(rows)
    const plan=fabricBatchPreview(rows,{keys:['a','b','note'],state:'required',hours:'24.00'})
    expect(plan.problem).toBe('')
    expect(plan.rows).toEqual([control,other])
    expect(plan.changes).toEqual([other])
    expect(JSON.stringify(rows)).toBe(before)
  })
  it('批量指定时长须校验，改为无需松布或待确认时清空原时长',()=>{
    const input={keys:['a'],state:'required'}
    for (const hours of [undefined,0,-1,100000,'24.005','NaN']) {
      expect(fabricBatchPreview([control],{...input,hours}).problem).toBeTruthy()
    }
    for (const hours of ['0.01','12.5',99999]) {
      expect(fabricBatchPreview([control],{...input,hours}).problem).toBe('')
    }
    for (const state of ['skip','pending']) {
      const plan=fabricBatchPreview([control],{...input,state,hours:'24'})
      expect(plan.problem).toBe('')
      expect(plan.hours).toBeUndefined()
      expect(plan.changes).toEqual([control])
    }
  })
  it('普通提示与 BOM 无关，质量、注意或附件也可独立作为内容',()=>{
    const row={...newEntry('note'),title:'双针'}
    expect(entryProblem(row,[])).toBeTruthy()
    expect(entryProblem({...row,attention:'勿拉伸'},[])).toBe('')
    expect(entryProblem({...row,attachments:[{ossId:'1'}]},[])).toBe('')
    expect(canUseEntry(row,'sew')).toBe(true)
  })
  it('同一控制可选多个颜色，编辑时排除自身，复制不能重复关联',()=>{
    expect(entryProblem(control,[control],true)).toBe('')
    expect([...materialOwners([control]).keys()]).toEqual([gray.key,blue.key])
    expect(entryProblem({...control,key:'new',state:'skip'},[control])).toContain('面布静置')
    expect(entryProblem({...control,materials:[gray,gray]},[])).toBeTruthy()
  })
  it('时长取正数，未确认允许暂存，明确无需松布不显示时长',()=>{
    for(const hours of [0,-2,100000,'0.001','NaN',undefined]) expect(entryProblem({...control,hours},[],true)).toBeTruthy()
    expect(entryProblem({...control,state:'pending'},[],false)).toBe('')
    expect(entryProblem({...control,state:'pending'},[],true)).toBeTruthy()
    expect(controlLabel({...control,state:'skip'})).toBe('无需松布')
    expect(controlLabel(control)).toBe('静置 24 小时')
  })
  it('按业务动作及条目类型识别松布，不依赖标识前缀',()=>{
    expect(canUseEntry(control,'sew')).toBe(false)
    expect(canUseEntry(control,'spread')).toBe(true)
    expect(canUseEntry(control,'relax')).toBe(true)
    expect(canUseEntry(newEntry('F:1::1'),'sew')).toBe(true)
  })
  it('旧版备份和工序快照保留原有键和说明',()=>{
    const fabric={material:gray,state:'required',hours:'12',note:'原说明'}
    const hint={key:'a',title:'检查',message:'对齐',quality:'平整'}
    const doc=readDraft({name:'旧版',remark:'',fabrics:[fabric],hints:[hint]})
    expect(doc.entries.map(row=>row.key)).toEqual([gray.key,'a'])
    expect(doc.entries[0].message).toBe('原说明')
    expect(readEntry({key:gray.key,fabric})).toEqual(doc.entries[0])
    expect(readDraft(doc)).toEqual(doc)
  })
})

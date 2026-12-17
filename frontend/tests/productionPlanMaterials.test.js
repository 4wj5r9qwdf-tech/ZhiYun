/*
 * 文件版本：1.3.0
 * 文件用途：回归验证物料预计到料量按 PO 剩余需求自动分配。
 * 功能目的：防止把本批全部数量塞入第一个 PO 或重复覆盖已有分配。
 * 设计思路：直接运行生产分配函数，按各目标 PO 断言顺序和数量。
 * 实现方法：覆盖到料自动分配、单位换算、批次回读及同物料的首次用料工段。
 * 关键约束：只在所选目标中分配，客供和自采分别核算，剩余留在本批。
 * 依赖与引用：../src/utils/productionPlanMaterials.ts；../../Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-08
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
/*
 * 文件用途：回归验证物料预计到料量按 PO 剩余需求自动分配。
 * 文件版本：1.3.0
 * 功能目的：防止把本批全部数量塞入第一个 PO 或重复覆盖已有分配。
 * 设计思路：直接运行生产分配函数，按各目标 PO 断言顺序和数量。
 * 实现方法：覆盖到料自动分配、单位换算、批次回读及同物料的首次用料工段。
 * 关键约束：只在所选目标中分配，客供和自采分别核算，剩余留在本批。
 * 依赖与引用：../src/utils/productionPlanMaterials.ts；../../Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间：2026-12-08
 * 最近修改时间：2026-12-12
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261212-覆盖排期齐料的交付范围及各供料来源
 * 最近测试时间、测试人员及结果：见任务文档。
 */
import assert from 'node:assert/strict'
import test from 'node:test'
import { convertFixedUnitQuantity } from '../src/utils/decimalDisplay.ts'
import {
  allocateMaterialBatch,carryMaterialStages,groupArrivalMaterials,inventoryQuantityForEntry,materialStageChanges,
  readArrivalBatches,readMaterialStage,scheduledMaterials,totalMaterialQuantity,writeArrivalBatches,
} from '../src/utils/productionPlanMaterials.ts'

const first = {poNumber:'000001'}
const second = {poNumber:'000002',deliveryIndex:0}
const needs = [
  {target:first,supply:'mixed',quantity:'2448'},
  {target:second,supply:'mixed',quantity:'77'},
]

test('排期预计齐料按交付批次及供料来源核对，只计入已定日期的分配', () => {
  const anotherBatch={...second,deliveryIndex:1}
  const preview={rows:[{key:'fabric',material:'面布',color:'灰色',suggestedStage:'sew',needs:[
    {target:second,supply:'customer',quantity:'2'},
    {target:second,supply:'purchase',quantity:'1.5'},
    {target:second,supply:'mixed',quantity:'0.5'},
    {target:anotherBatch,supply:'mixed',quantity:'5'},
  ]}]}
  const batch=(date,supply,quantity,allocations)=>({date,supply,quantity,
    allocations:allocations.map(([target,quantity])=>({target,quantity}))})
  const arrangements=[{key:'fabric',stageKey:'cut',batches:[
    batch('2026-12-20','purchase','1.75',[[second,'1.75']]),
    batch('2026-12-18','customer','7.25',[[second,'2.25'],[anotherBatch,'5']]),
    batch(null,'purchase','2',[[second,'2']]),
    batch('2026-12-17',null,'2',[[second,'2']]),
    batch('2026-12-16','purchase',null,[[second,'2']]),
  ]}]
  assert.deepEqual(scheduledMaterials(preview,arrangements,second),
    [{name:'面布 · 灰色',stageKey:'cut',readyDate:'2026-12-20'}])
  assert.equal(scheduledMaterials(preview,arrangements,anotherBatch)[0].readyDate,'2026-12-18')
  assert.equal(scheduledMaterials(preview,arrangements,first).length,0)
  assert.equal(scheduledMaterials(preview,[{...arrangements[0],batches:arrangements[0].batches.slice(1)}],second)[0].readyDate,undefined)
})

test('先补第一个 PO，再补第二个，超过所有需求的数量留在本批', () => {
  const batch = {supply:'customer',quantity:'3000',allocations:[{target:second},{target:first,quantity:'3000'}]}
  const allocations = allocateMaterialBatch(needs,batch,[])
  assert.deepEqual(allocations,[{target:first,quantity:'2448'},{target:second,quantity:'77'}])
  assert.equal(totalMaterialQuantity([batch.quantity,...allocations.map(item=>'-'+item.quantity)]),'475')
  assert.deepEqual(allocateMaterialBatch(needs,{...batch,quantity:'2490'},[]).map(item=>item.quantity),['2448','42'])
})

test('只给已选 PO 分配，并扣除该物料其他批次的占用', () => {
  const batch = {supply:'customer',quantity:'44.32',allocations:[{target:second}]}
  const other = {supply:'purchase',quantity:'32.69',allocations:[{target:second,quantity:'32.69'}]}
  assert.deepEqual(allocateMaterialBatch(needs,batch,[other]),[{target:second,quantity:'44.31'}])
})

test('扣减混合额度时优先保留客供与自采的专用需求', () => {
  const mixedNeeds = [
    {target:first,supply:'customer',quantity:'4.5'},
    {target:first,supply:'purchase',quantity:'2.6'},
    {target:first,supply:'mixed',quantity:'1.5'},
    {target:second,supply:'purchase',quantity:'3'},
  ]
  const reserved = [
    {supply:'purchase',allocations:[{target:first,quantity:'3.3'}]},
    {allocations:[{target:first,quantity:'0.2'}]},
  ]
  const batch={supply:'customer',quantity:'10',allocations:[{target:first},{target:second}]}
  assert.deepEqual(allocateMaterialBatch(mixedNeeds,batch,reserved),[
    {target:first,quantity:'5.1'},{target:second,quantity:'0'},
  ])
  assert.deepEqual(allocateMaterialBatch(mixedNeeds,{...batch,supply:undefined},reserved),[{target:first},{target:second}])
})

test('固定采购单位精确换算库存数量并用于 PO 分配', () => {
  const unit={unitId:'11',name:'盒',mode:'FIXED',inventoryFactor:'200',purchase:true,usage:false}
  const quantity=inventoryQuantityForEntry({unitId:'11',quantity:'15'},unit)
  assert.equal(quantity,'3000')
  const batch={supply:'purchase',quantity,allocations:[{target:first},{target:second}]}
  assert.deepEqual(allocateMaterialBatch(needs,batch,[]).map(item=>item.quantity),['2448','77'])
  assert.equal(inventoryQuantityForEntry({unitId:'11',quantity:'0.03'},{...unit,inventoryFactor:'1.25'}),'0.0375')
  assert.equal(inventoryQuantityForEntry({unitId:'11',quantity:'0'},{...unit,inventoryFactor:'1.25'}),'0')
})

test('实际换算的辅助单位只采用明确填写的预计库存数量', () => {
  const unit={unitId:'12',name:'卷',mode:'VARIABLE',purchase:false,usage:true}
  assert.equal(inventoryQuantityForEntry({unitId:'12',quantity:'2'},unit),null)
  assert.equal(inventoryQuantityForEntry({unitId:'12',quantity:'2',estimatedInventoryQuantity:'78.5'},unit),'78.5')
})

test('到料需求按固定系数显示精确或近似的替代单位数量', () => {
  assert.deepEqual(convertFixedUnitQuantity('2549','20'),{value:'127.45',approximate:false})
  assert.deepEqual(convertFixedUnitQuantity('6812','200'),{value:'34.06',approximate:false})
  assert.deepEqual(convertFixedUnitQuantity('1','3'),{value:'0.33333333',approximate:true})
  assert.deepEqual(convertFixedUnitQuantity('1','999999999'),{value:'0',approximate:true})
  assert.deepEqual(convertFixedUnitQuantity('9007199254740993','0.5'),{value:'18014398509481986',approximate:false})
  assert.equal(convertFixedUnitQuantity('2549','0'),null)
  assert.equal(convertFixedUnitQuantity('2549',''),null)
})

test('同一物料散落在原算料结果各处的颜色和规格在主表合成一行', () => {
  const first={key:'6::3:8',material:'MAT00001 · 面布',color:'灰色'}
  const white={key:'6::2:8',material:first.material,color:'白色'}
  const black={key:'6::1:8',material:first.material,color:'黑色'}
  const other={key:'9::3:8',material:'MAT00002 · 里布',color:'灰色'}
  const materials=groupArrivalMaterials([other,first,white,black])
  assert.deepEqual(materials.map(material=>material.key),['6','9'])
  assert.deepEqual(materials[0].rows,[first,white,black])
})

test('共用批次支持不同录入单位并保留原来的独立历史批次', () => {
  const gray={key:'6::3:8'},black={key:'6::1:8'},date='2026-12-10'
  const batchKey='11111111111111111111111111111111'
  const saved=[
    {key:gray.key,batches:[{date,supply:'customer',quantity:'40',batchKey,allocations:[],
      entry:{unitId:'盒',quantity:'2'}}]},
    {key:black.key,batches:[{date,supply:'customer',quantity:'10',batchKey,allocations:[]},
      {date,supply:'customer',quantity:'1',allocations:[]}]},
  ]
  const batches=readArrivalBatches([gray,black],saved)
  assert.equal(batches.length,2)
  assert.equal(batches[0].lines.length,2)
  assert.equal(batches[0].lines[0].entry.quantity,'2')
  assert.equal(batches[0].lines[1].entry,undefined)
  batches[0].date='2026-12-11'
  batches[0].lines[0].entry.quantity='3'
  const result=writeArrivalBatches(batches)
  assert.deepEqual(result.get(black.key).map(batch=>[batch.date,batch.batchKey]),[
    ['2026-12-11',batchKey],[date,undefined],
  ])
  assert.equal(saved[0].batches[0].date,date)
  assert.equal(saved[0].batches[0].entry.quantity,'2')
})

test('一次设置所有规格颜色的工段，回读显示同一工段并保留批次', () => {
  const gray={key:'6:22:3:8',suggestedStage:'cut'}
  const black={key:'6:23:1:8',suggestedStage:'cut'}
  const white={key:'6:22:2:8',suggestedStage:'cut'}
  const rows=[gray,black,white]
  const batch={date:'2026-12-10',quantity:'20',supply:'customer',allocations:[{target:first,quantity:'12'}]}
  const stored=new Map([[gray.key,{key:gray.key,stageKey:'cut',batches:[batch]}]])
  assert.deepEqual(readMaterialStage(rows,stored),{savedStage:undefined,effectiveStage:'cut',mixed:false})

  const changes=materialStageChanges(rows,stored,'sewing')
  assert.deepEqual(changes,[
    {key:gray.key,stageKey:'sewing',batches:[batch]},
    {key:black.key,stageKey:'sewing',batches:[]},
    {key:white.key,stageKey:'sewing',batches:[]},
  ])
  const reloaded=new Map(JSON.parse(JSON.stringify(changes)).map(row=>[row.key,row]))
  assert.deepEqual(readMaterialStage(rows,reloaded),{savedStage:'sewing',effectiveStage:'sewing',mixed:false})
  assert.equal(stored.get(gray.key).stageKey,'cut')
  const cleared=materialStageChanges(rows,reloaded,null)
  assert.deepEqual(cleared.map(row=>row.stageKey),[null,null,null])
  assert.deepEqual(cleared[0].batches,[batch])
  assert.equal(readMaterialStage(rows,new Map(cleared.map(row=>[row.key,row]))).effectiveStage,'cut')
})

test('重新算料时新色规继承统一工段，失效批次保留供核对', () => {
  const gray={key:'6:22:3:8',suggestedStage:'cut'}
  const black={key:'6:23:1:8',suggestedStage:'cut'}
  const white={key:'6:22:2:8',suggestedStage:'cut'}
  const blue={key:'6:22:4:8',suggestedStage:'cut'}
  const other={key:'9:22:4:8',suggestedStage:'cut'}
  const original=[
    {key:gray.key,stageKey:'sewing',batches:[{date:'2026-12-11',allocations:[]}]},
    {key:black.key,stageKey:'sewing',batches:[]},
    {key:blue.key,stageKey:'sewing',batches:[]},
  ]
  assert.deepEqual(carryMaterialStages([gray,black,blue],[blue,white,other],original),[
    original[0],original[2],{key:white.key,stageKey:'sewing',batches:[]},
  ])
  const legacy=[original[0],{...original[1],stageKey:'cut'}]
  assert.deepEqual(carryMaterialStages([gray,black],[gray,black,white],legacy),legacy)
  assert.equal(readMaterialStage([gray,black],new Map(legacy.map(row=>[row.key,row]))).mixed,true)
})

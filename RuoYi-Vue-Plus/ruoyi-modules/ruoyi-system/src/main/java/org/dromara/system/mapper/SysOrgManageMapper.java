/*
 * 文件用途：承载织云 ERP 对上游框架“SysOrgManageMapper”能力的项目扩展或适配。
 * 文件版本：1.0.0
 * 功能目的：承载织云 ERP 对上游框架“SysOrgManageMapper”能力的项目扩展或适配。
 * 设计思路：保留上游框架结构和原版权，仅在必要扩展点接入织云组织、权限、审批、审计或 AI 契约。
 * 实现方法：沿用既有框架接口和服务，在本项目改动处完成适配；具体影响以关联任务和代码为准。
 * 关键约束：必须保留原作者和许可证声明；JY 仅登记实际项目改造责任。
 * 依赖与引用：Docs/规范/开发规范.md；Docs/规范/多人协作与任务交接.md；Docs/项目记录/功能实现状态.md
 * 初始开发人员：上游原作者/许可证：保留源文件既有声明；本项目改造责任人：JY
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-01
 * 修改标记：ZY-ERP-20261201-组织管辖名称查询返回目标ID供数据范围过滤
 * 最近测试时间：2026-12-01
 * 测试人员：Codex（智能体）
 * 测试状态：通过（相关 Maven reactor 编译与测试构建）
 * 测试范围与记录位置：管辖名称查询包含目标组织 ID 供数据范围过滤；尚无针对数据库数据范围查询的集成用例
 */
package org.dromara.system.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 部门业务管辖关联 Mapper（管理部门↔被管部门，多对多；与组织树层级无关）。
 * 表 sys_org_manage(manage_org_id, managed_org_id)，无独立实体，纯注解 SQL。
 *
 * @author织云
 */
public interface SysOrgManageMapper {

    /** 查某部门管辖的被管部门ID列表 */
    @Select("SELECT managed_org_id FROM sys_org_manage WHERE manage_org_id = #{manageOrgId} ORDER BY managed_org_id")
    List<Long> selectManagedIds(@Param("manageOrgId") Long manageOrgId);

    /** 清空某部门的管辖关系 */
    @Delete("DELETE FROM sys_org_manage WHERE manage_org_id = #{manageOrgId}")
    int deleteByManageOrgId(@Param("manageOrgId") Long manageOrgId);

    /** 新增一条管辖关系（ignore 重复） */
    @Insert("INSERT INTO sys_org_manage (manage_org_id, managed_org_id, create_time) " +
        "VALUES (#{manageOrgId}, #{managedOrgId}, now()) ON CONFLICT DO NOTHING")
    int insertManage(@Param("manageOrgId") Long manageOrgId, @Param("managedOrgId") Long managedOrgId);

    /** 全量统计：每个管辖方管了多少被管部门（别名必须加引号，否则 PG 折叠成小写取不到） */
    @Select("SELECT manage_org_id AS \"manageOrgId\", COUNT(*) AS cnt FROM sys_org_manage GROUP BY manage_org_id")
    List<Map<String, Object>> selectManagedCounts();

    /** 全量名单：返回管辖方及被管方ID，供服务层按调用人组织数据范围过滤后再展示名称。 */
    @Select("SELECT m.manage_org_id AS \"orgId\", m.managed_org_id AS \"managedOrgId\", o.org_name AS \"orgName\" FROM sys_org_manage m JOIN sys_org o ON o.org_id = m.managed_org_id ORDER BY m.manage_org_id, o.org_id")
    List<Map<String, Object>> selectManagedNames();

    /** 被管部门是否被引用（删除部门前校验） */
    @Select("SELECT COUNT(*) FROM sys_org_manage WHERE managed_org_id = #{orgId}")
    int countManaged(@Param("orgId") Long orgId);
}

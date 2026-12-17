/*
 * 文件版本：1.0.0
 * 文件用途：定义角色查询、基础资料、数据范围和菜单权限服务契约。
 * 功能目的：让角色基础编辑、组织范围及菜单授权分别维护，避免互相覆盖。
 * 设计思路：保留 RuoYi 原有服务接口及作者声明；明确范围读写的事务与校验责任。
 * 实现方法：由控制器校验权限、并发快照并持有角色行锁后调用范围保存方法。
 * 关键约束：范围服务不修改菜单授权；原有数据权限规则不在此改变。
 * 依赖与引用：SysRoleServiceImpl；SysRoleController；Docs/API/角色管理API.md
 * 初始开发人员：上游原作者，见下方原声明
 * 初始开发时间：待追溯
 * 当前责任人：JY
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
 * 文件用途：定义角色查询、基础资料、数据范围和菜单权限服务契约。
 * 文件版本：1.0.0
 * 功能目的：让角色基础编辑、组织范围及菜单授权分别维护，避免互相覆盖。
 * 设计思路：保留 RuoYi 原有服务接口及作者声明；明确范围读写的事务与校验责任。
 * 实现方法：由控制器校验权限、并发快照并持有角色行锁后调用范围保存方法。
 * 关键约束：范围服务不修改菜单授权；原有数据权限规则不在此改变。
 * 依赖与引用：SysRoleServiceImpl；SysRoleController；Docs/API/角色管理API.md
 * 初始开发人员：上游原作者，见下方原声明；初始开发时间：待追溯；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-角色数据范围保存
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：后端回归及隔离接口实测通过
 */
package org.dromara.system.service;

import org.dromara.common.core.domain.PageResult;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.system.domain.SysUserRole;
import org.dromara.system.domain.bo.SysRoleBo;
import org.dromara.system.domain.vo.SysRoleVo;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 角色业务层
 *
 * @author Lion Li
 */
public interface ISysRoleService {

    /**
     * 分页查询角色列表
     *
     * @param role      查询条件
     * @param pageQuery 分页参数
     * @return 角色分页列表
     */
    PageResult<SysRoleVo> selectPageRoleList(SysRoleBo role, PageQuery pageQuery);

    /**
     * 根据条件查询角色数据
     *
     * @param role 角色信息
     * @return 角色列表
     */
    List<SysRoleVo> selectRoleList(SysRoleBo role);

    /**
     * 根据用户ID查询角色列表
     *
     * @param userId 用户ID
     * @return 角色列表
     */
    List<SysRoleVo> selectRolesByUserId(Long userId);

    /**
     * 根据用户ID查询角色列表(包含被授权状态)
     *
     * @param userId 用户ID
     * @return 角色列表
     */
    List<SysRoleVo> selectRolesAuthByUserId(Long userId);

    /**
     * 根据用户ID查询角色权限
     *
     * @param userId 用户ID
     * @return 权限列表
     */
    Set<String> selectRolePermissionByUserId(Long userId);

    /**
     * 查询所有角色
     *
     * @return 角色列表
     */
    List<SysRoleVo> selectRoleAll();

    /**
     * 根据用户ID获取角色选择框列表
     *
     * @param userId 用户ID
     * @return 选中角色ID列表
     */
    List<Long> selectRoleListByUserId(Long userId);

    /**
     * 通过角色ID查询角色
     *
     * @param roleId 角色ID
     * @return 角色对象信息
     */
    SysRoleVo selectRoleById(Long roleId);

    /**
     * 通过角色ID串查询角色
     *
     * @param roleIds 角色ID串
     * @return 角色列表信息
     */
    List<SysRoleVo> selectRoleByIds(Collection<Long> roleIds);

    /**
     * 校验角色名称是否唯一
     *
     * @param role 角色信息
     * @return 是否唯一
     */
    boolean checkRoleNameUnique(SysRoleBo role);

    /**
     * 校验角色权限是否唯一
     *
     * @param role 角色信息
     * @return 是否唯一
     */
    boolean checkRoleKeyUnique(SysRoleBo role);

    /**
     * 校验角色是否允许操作
     *
     * @param role 角色信息
     */
    void checkRoleAllowed(SysRoleBo role);

    /**
     * 校验角色是否有数据权限
     *
     * @param roleId 角色id
     */
    void checkRoleDataScope(Long roleId);

    /**
     * 校验角色是否有数据权限
     *
     * @param roleIds 角色ID列表（支持传单个ID）
     */
    void checkRoleDataScope(Collection<Long> roleIds);

    /**
     * 通过角色ID查询角色使用数量
     *
     * @param roleId 角色ID
     * @return 绑定用户数量
     */
    long countUserRoleByRoleId(Long roleId);

    /**
     * 新增保存角色信息
     *
     * @param bo 角色信息
     * @return 影响行数
     */
    int insertRole(SysRoleBo bo);

    /**
     * 修改角色基础信息（不包含菜单/数据权限）。
     *
     * @param bo 角色信息
     * @return 影响行数
     */
    int updateRoleBaseInfo(SysRoleBo bo);

    /** 查询角色实际保存的全部组织 ID，不按树的父子勾选规则裁剪。 */
    List<Long> selectRoleOrgIds(Long roleId);

    /** 仅更新数据范围和自定义组织关联；调用方需持有角色锁并完成权限校验。 */
    void updateRoleDataScope(Long roleId, SysRoleBo.ScopeChange change);

    /**
     * 修改角色菜单权限，不修改数据范围。
     *
     * @param bo 角色权限参数
     * @return 影响行数
     */
    int updateRolePermission(SysRoleBo bo);

    /**
     * 修改角色状态
     *
     * @param roleId 角色ID
     * @param status 角色状态
     * @return 影响行数
     */
    int updateRoleStatus(Long roleId, String status);


    /**
     * 通过角色ID删除角色
     *
     * @param roleId 角色ID
     * @return 影响行数
     */
    int deleteRoleById(Long roleId);

    /**
     * 批量删除角色信息
     *
     * @param roleIds 需要删除的角色ID
     * @return 影响行数
     */
    int deleteRoleByIds(Collection<Long> roleIds);

    /**
     * 取消授权用户角色
     *
     * @param userRole 用户和角色关联信息
     * @return 影响行数
     */
    int deleteAuthUser(SysUserRole userRole);

    /**
     * 批量取消授权用户角色
     *
     * @param roleId  角色ID
     * @param userIds 需要取消授权的用户数据ID
     * @return 影响行数
     */
    int deleteAuthUsers(Long roleId, Collection<Long> userIds);

    /**
     * 批量选择授权用户角色
     *
     * @param roleId  角色ID
     * @param userIds 需要删除的用户数据ID
     * @return 影响行数
     */
    int insertAuthUsers(Long roleId, Collection<Long> userIds);

    /**
     * 根据角色ID清除该角色关联的所有在线用户的登录状态（踢出在线用户）
     *
     * <p>
     * 先判断角色是否绑定用户，若无绑定则直接返回
     * 然后遍历当前所有在线Token，查找拥有该角色的用户并强制登出
     * 注意：在线用户量过大时，操作可能导致 Redis 阻塞，需谨慎调用
     * </p>
     *
     * @param roleId 角色ID
     */
    void cleanOnlineUserByRole(Long roleId);

    /**
     * 根据用户ID列表清除对应在线用户的登录状态（踢出指定用户）
     *
     * <p>
     * 遍历当前所有在线Token，匹配用户ID列表中的用户，强制登出
     * 注意：在线用户量过大时，操作可能导致 Redis 阻塞，需谨慎调用
     * </p>
     *
     * @param userIds 需要清除的用户ID列表
     */
    void cleanOnlineUser(Collection<Long> userIds);

}

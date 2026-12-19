/*
 * 文件版本：1.0.1
 * 文件用途：流程实例直接删除的校验与事件通知。
 * 功能目的：保留业务单据的审批待办、结果和历史追溯依据。
 * 设计思路：运行和历史删除进入同一链路，先校验操作权限，再检查整批业务关联。
 * 实现方法：按删除目标实例主键和流程业务键查询审批关联，通过校验后才发布删除事件。
 * 关键约束：任一实例关联业务审批即拒绝整批直接删除，不触发清理或删除事件。
 * 依赖与引用：sql/审批业务实例关联_20261114.sql；Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
 * 初始开发人员：may（原类标注）
 * 初始开发时间：待追溯
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-审批实例与套装历史配套，拒绝直接删除已关联业务审批的流程实例。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 运行与历史删除、权限及批量拦截回归通过。
 * 测试范围与记录位置：Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
 */
package org.dromara.workflow.liteflow.instance;

import cn.hutool.core.util.ObjectUtil;
import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StreamUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.warm.flow.core.entity.Definition;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.core.service.DefService;
import org.dromara.workflow.common.ConditionalOnEnable;
import org.dromara.workflow.domain.context.InstanceDeleteContext;
import org.dromara.workflow.handler.FlowProcessEventHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Map;
import java.util.function.Function;

/**
 * 校验实例删除权限及业务关联，通过后发布删除事件。
 *
 * @author may
 */
@ConditionalOnEnable
@RequiredArgsConstructor
@Slf4j
@LiteflowComponent("instanceDeleteEvent")
public class InstanceDeleteEventComponent extends NodeComponent {

    private final DefService defService;
    private final FlowProcessEventHandler flowProcessEventHandler;
    private final NamedParameterJdbcTemplate jdbc;

    @Override
    public void process() {
        InstanceDeleteContext context = getContextBean(InstanceDeleteContext.class);
        String userId = LoginHelper.getUserIdStr();
        // 保留现有创建人及超管权限检查，避免先向无权操作的人暴露审批关联。
        context.getFlowInstances().forEach(flowInstance -> {
            if (!LoginHelper.isSuperAdmin() && !flowInstance.getCreateBy().equals(userId)) {
                throw new ServiceException("权限不足，无法删除流程实例信息!");
            }
        });

        // 实例 ID 覆盖执行组件使用的整批删除目标。业务键覆盖启动关联尚未回填实例 ID 的情况。
        // 运行、历史、普通审核和反审核均保留关联，不按业务类型或审批状态筛选。
        Boolean linked = jdbc.queryForObject("""
            SELECT EXISTS (
                SELECT 1 FROM sys_approval_business_instance
                WHERE instance_id IN (:instanceIds) OR business_key IN (:businessKeys)
            )
            """, Map.of(
            "instanceIds", context.getDeleteInstanceIds(),
            "businessKeys", StreamUtils.toList(context.getFlowInstances(), Instance::getBusinessId)
        ), Boolean.class);
        if (Boolean.TRUE.equals(linked)) {
            // 在发布任何删除事件前拒绝整批，后续清理抄送、待办和历史的组件也不会执行。
            throw new ServiceException("所选流程实例已关联业务审批，不能直接删除。审批中的流程请按原有撤回或终止流程处理。");
        }

        // 无业务审批关联的流程沿用原删除通知。定义缺失时仍跳过该实例的通知。
        Map<Long, Definition> definitionMap = StreamUtils.toMap(
            defService.getByIds(StreamUtils.toList(context.getFlowInstances(), Instance::getDefinitionId)),
            Definition::getId,
            Function.identity()
        );
        context.getFlowInstances().forEach(instance -> {
            Definition definition = definitionMap.get(instance.getDefinitionId());
            if (ObjectUtil.isNull(definition)) {
                log.warn("实例 ID: {} 对应的流程定义信息未找到，跳过删除事件触发。", instance.getId());
                return;
            }
            flowProcessEventHandler.processDeleteHandler(definition.getFlowCode(), instance.getBusinessId());
        });
    }

}

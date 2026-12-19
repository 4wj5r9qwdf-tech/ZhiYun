/*
 * 文件版本：1.0.0
 * 文件用途：验证正式打印模板的数据校验、持久化和修订冲突。
 * 功能目的：覆盖两套打印引擎的模板契约和非法设置。
 * 设计思路：结构校验与数据库回读分开执行。
 * 实现方法：通过 JVM 单元测试及 PostgreSQL 回滚事务验证。
 * 关键约束：数据库用例只使用显式启用的隔离实例。
 * 依赖与引用：sql/打印模板_20261216.sql；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-16
 * 当前责任人：待确认
 * 最近修改人员：Codex（整合）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261216-正式打印模板，整合打印模板维护。
 * 最近测试时间：2026-12-19
 * 测试人员：Codex（整合）
 * 测试状态：隔离 PostgreSQL 及 Maven 契约测试通过。
 * 测试范围与记录位置：模板校验、保存回读和修订冲突，见 Maven Surefire 报告。
 */
package org.dromara.web.controller;

import cn.hutool.extra.spring.SpringUtil;
import tools.jackson.databind.json.JsonMapper;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BusinessPrintTemplateControllerTest {
    private static final Map<String,Object> PAPER=Map.of("width",210,"height",297,"margins",List.of(12,12,12,12));
    private static final Map<String,Object> PDF=Map.of("schemas",List.of(List.of(Map.of("name","品牌名称","zyField","name"))));

    private static BusinessPrintTemplateController.TemplateInput template(String name, Map<String,Object> design, Integer revision) {
        return new BusinessPrintTemplateController.TemplateInput(name,"pdfme","brand",PAPER,design,revision);
    }

    @Test
    void rejectsExecutableTemplateAndInvalidRevisionBeforeWriting() {
        var database=mock(JdbcTemplate.class);
        var controller=new BusinessPrintTemplateController(database);
        var invalid=Map.<String,Object>of("schemas",List.of(List.of(Map.of("formatter","function(){return 1}"))));
        assertThrows(ServiceException.class,()->controller.create(template("异常",invalid,null)));
        for (var unsafe:List.of(Map.of("rowsColumnsMerge","function(){return []}"),
            Map.of("paperNumberFormat","${paperNo}"),Map.of("title","<b>示例</b>"))) {
            var hiprint=new BusinessPrintTemplateController.TemplateInput("异常","hiprint","brand",PAPER,
                Map.of("panels",List.of(Map.of("options",unsafe))),null);
            assertThrows(ServiceException.class,()->controller.create(hiprint));
        }
        assertThrows(ServiceException.class,()->controller.update(9L,template("异常",PDF,null)));
        var remotePdf=Map.<String,Object>of("schemas",PDF.get("schemas"),"basePdf","https://example.com/sample.pdf");
        assertThrows(ServiceException.class,()->controller.create(template("外部底稿",remotePdf,null)));
        verifyNoInteractions(database);
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_VERIFY_PRINT_TEMPLATE_DATABASE",matches="true")
    void createsReadsUpdatesAndDeletesWithinRolledBackDevelopmentTransaction() {
        String host=System.getenv("DB_HOST");
        assertTrue("127.0.0.1".equals(host)||"localhost".equals(host), "只在本机开发库执行");
        var dataSource=new DriverManagerDataSource(
            "jdbc:postgresql://"+host+":"+System.getenv("DB_PORT")+"/"+System.getenv("DB_NAME"),
            System.getenv("DB_USER"),System.getenv("DB_PASSWORD"));
        var jdbc=new JdbcTemplate(dataSource);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        tx.executeWithoutResult(status->{
            // 只替代本次事务的审计用户标识，不创建登录会话、不变更角色或实际授权。
            try(var login=mockStatic(LoginHelper.class);var spring=mockStatic(SpringUtil.class)){
                spring.when(()->SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
                login.when(LoginHelper::getUserId).thenReturn(0L);
                status.setRollbackOnly();
                var controller=new BusinessPrintTemplateController(jdbc);
                String name="【测试】打印模板 "+UUID.randomUUID();
                // 大于旧版模板限额的内嵌资源也可保存和回读。此处只验证持久化，PDF 输出由浏览器验收。
                var design=Map.<String,Object>of("schemas",PDF.get("schemas"),"basePdf","data:application/pdf;base64,"+"A".repeat(1_300_000),
                    "zyFonts",Map.of(),"zyColorType","cmyk");
                var created=controller.create(template(name,design,null)).getData();
                Long id=Long.valueOf(created.get("id").toString());
                assertEquals("brand",controller.detail(id).getData().get("businessType"));
                assertEquals(design,controller.detail(id).getData().get("design"));
                assertEquals(1L,controller.list("pdfme","brand",name,1,20).getData().get("total"));
                assertThrows(ServiceException.class,()->controller.create(template(name,PDF,null)));
                // PostgreSQL 遇到唯一冲突后，本事务直接结束并回滚。
            }
        });
        tx.executeWithoutResult(status->{
            try(var login=mockStatic(LoginHelper.class);var spring=mockStatic(SpringUtil.class)){
                spring.when(()->SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
                login.when(LoginHelper::getUserId).thenReturn(0L);
                status.setRollbackOnly();
                var controller=new BusinessPrintTemplateController(jdbc);
                String name="【测试】打印模板 "+UUID.randomUUID();
                var created=controller.create(template(name,PDF,null)).getData();
                Long id=Long.valueOf(created.get("id").toString());
                var updated=controller.update(id,template(name+" 修改",PDF,1)).getData();
                assertEquals(2,updated.get("revision"));
                assertThrows(ServiceException.class,()->controller.update(id,template("旧版",PDF,1)));
                var labelDesign=Map.<String,Object>of("panels",List.of(Map.of("printElements",List.of(
                    Map.of("options",Map.of("field","code","textType","barcode"),"printElementType",Map.of("type","text"))))));
                var label=new BusinessPrintTemplateController.TemplateInput(name,"hiprint","label",
                    Map.of("width",80,"height",50,"margins",List.of(2,3,2,3)),labelDesign,null);
                assertEquals(labelDesign,controller.create(label).getData().get("design"));
                assertEquals(1L,controller.list("hiprint","label",name,1,20).getData().get("total"));
                controller.remove(id,2);
                assertThrows(ServiceException.class,()->controller.detail(id));
            }
        });
    }
}

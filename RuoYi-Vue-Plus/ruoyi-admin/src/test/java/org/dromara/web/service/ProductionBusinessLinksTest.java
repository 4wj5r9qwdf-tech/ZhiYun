/*
 * 文件版本：1.0.0
 * 文件用途：生产业务关联的规则及隔离数据库回归。
 * 功能目的：验证多工序、跨工段、过期修订、档案保护和业务识别。
 * 设计思路：普通测试使用内存资料，开发库验证额外要求显式开关和本机地址。
 * 实现方法：单事务内创建独立测试模式，不使用公共业务表，结束回滚。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：ProductionBusinessLinks、sql/生产业务关联设置_20261215.sql。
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
/*
 * 文件用途：生产业务关联的规则及隔离数据库回归。
 * 功能目的：验证多工序、跨工段、过期修订、档案保护和业务识别。
 * 设计思路：普通测试使用内存资料，开发库验证额外要求显式开关和本机地址。
 * 实现方法：单事务内创建独立测试模式，不使用公共业务表，结束回滚。
 * 依赖与引用：ProductionBusinessLinks、sql/生产业务关联设置_20261215.sql。
 * 维护责任 JY，Codex 辅助，2026-12-15。结果见生产业务关联设置功能任务。
 */
package org.dromara.web.service;

import cn.dev33.satoken.stp.StpUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.controller.ProductionCatalogController;
import static org.mockito.Mockito.mockStatic;
import org.dromara.web.service.ProductionBusinessLinks.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ProductionBusinessLinksTest {
    private Settings empty() {
        var operations = new HashMap<String,Selection>();
        ProductionBusinessLinks.ACTIONS.forEach(action -> operations.put(action.key(),new Selection(List.of(),"")));
        return new Settings(1,operations);
    }
    private final View source = new View(ProductionBusinessLinks.ACTIONS,
        List.of(new Choice("11","X","人工","1","裁剪","RG"),new Choice("12","Y","机器","2","准备","JQ")),empty());

    @Test
    void allowsEmptyAndDifferentStages() {
        var data = empty();
        ProductionBusinessLinks.validate(data,source);
        data.operations().put("relax",new Selection(List.of("11","12"),"12"));
        ProductionBusinessLinks.validate(data,source);
    }

    @Test
    void requiresCompleteTemplateAndExistingRecords() {
        var data = empty();
        data.operations().put("relax",new Selection(List.of("99"),"99"));
        assertThrows(ServiceException.class,() -> ProductionBusinessLinks.validate(data,source));
        data.operations().remove("relax");
        assertThrows(ServiceException.class,() -> ProductionBusinessLinks.validate(data,source));
    }

    @Test
    void rejectsDuplicateUseAndUnselectedDefault() {
        var data = empty();
        data.operations().put("relax",new Selection(List.of("11","12"),"11"));
        ProductionBusinessLinks.validate(data,source);
        data.operations().put("spread",new Selection(List.of("11"),"11"));
        assertThrows(ServiceException.class,() -> ProductionBusinessLinks.validate(data,source));
        data.operations().put("spread",new Selection(List.of(),""));
        data.operations().put("relax",new Selection(List.of("11"),"12"));
        assertThrows(ServiceException.class,() -> ProductionBusinessLinks.validate(data,source));
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_LINKS_TEST_DB",matches="1")
    void isolatedRoundTripAndReferenceGuards() throws Exception {
        var env = System.getenv();
        assertTrue(Set.of("localhost","127.0.0.1","::1").contains(env.get("DB_HOST")));
        var ds = new DriverManagerDataSource("jdbc:postgresql://"+env.get("DB_HOST")+":"+env.get("DB_PORT")+"/"+env.get("DB_NAME"),
            env.get("DB_USER"),env.get("DB_PASSWORD"));
        var script = Files.readString(Path.of("../../sql/生产业务关联设置_20261215.sql"))
            .replace("BEGIN;","").replace("COMMIT;","");
        var archive = Files.readString(Path.of("../../sql/工段关联归档_20261215.sql"))
            .replace("BEGIN;","").replace("COMMIT;","");
        var jdbc = new JdbcTemplate(ds);
        var links = new ProductionBusinessLinks(jdbc);
        var request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
                // 不回退 public，测试只要初始化失败就整体失败，严禁读写现存的参数与档案。
                tx.setRollbackOnly();
                String schema = "test_links_"+UUID.randomUUID().toString().replace("-","");
                jdbc.execute("CREATE SCHEMA "+schema);
                jdbc.execute("SET LOCAL search_path TO "+schema);
                jdbc.execute("CREATE TABLE sys_tag (id bigint)");
                jdbc.execute("CREATE TABLE biz_production_stage (id bigint primary key,code text,name text,status text,sort_order int)");
                jdbc.execute("CREATE TABLE sys_user(user_id bigint,nick_name text,user_name text)");
                jdbc.execute("""
                    CREATE TABLE biz_production_operation (
                        id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,code text,name text,status text,stage_id bigint,
                        sort_order int default 0,mnemonic_code text,remark text,revision int default 1,
                        supports_time boolean,supports_count boolean,created_by bigint,updated_by bigint,
                        created_at timestamptz default now(),updated_at timestamptz default now())
                    """);
                jdbc.execute("INSERT INTO biz_production_stage VALUES(1,'A','测试甲','0',1)");
                jdbc.execute("INSERT INTO biz_production_operation(id,code,name,status,stage_id) VALUES(11,'B','测试乙','0',1),(12,'C','测试丙','0',1),(13,'D','测试停用','1',1)");
                jdbc.execute(script);
                var input = links.read().settings();
                assertEquals(empty(),input);

                input.operations().put("relax",new Selection(List.of("11","12"),"12"));
                var saved = links.save(input,1);
                assertNotNull(request.getAttribute("zhiyun.audit"));
                // 模拟旧库已有默认工序和手工工段。重复升级不改关联，旧工段只保留存档。
                jdbc.execute("CREATE TABLE biz_production_stage_link(role_key text,stage_id bigint REFERENCES biz_production_stage(id))");
                jdbc.execute("INSERT INTO biz_production_stage_link VALUES('cut',1)");
                jdbc.execute(archive);
                jdbc.execute(archive);
                assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM biz_production_stage_link_archive",Integer.class));
                jdbc.execute(script);
                assertEquals(saved,links.read());
                assertEquals(2,saved.operations().size());
                assertThrows(ServiceException.class,() -> links.save(input,1));
                assertThrows(ServiceException.class,() -> ProductionBusinessLinks.checkUnlinked(jdbc,true,1));
                assertThrows(ServiceException.class,() -> ProductionBusinessLinks.checkUnlinked(jdbc,false,11));
                jdbc.execute("UPDATE biz_production_operation SET name='测试改名',code='F' WHERE id=11");
                var row = jdbc.queryForMap("SELECT id::text id,stage_id::text AS \"stageId\" FROM biz_production_operation WHERE id=11");
                ProductionBusinessLinks.identify(jdbc,List.of(row));
                assertEquals("relax",((Action)row.get("businessAction")).key());
                assertFalse(row.containsKey("businessRoles"));
                // 档案更换业务后，原组仅剩一道，自动接替默认项。旧参数页不得覆盖单条调整。
                var change = new Change("spread",2);
                links.lockForChange(change,false);
                links.changeOperation(12,change,1);
                var updated = links.read().settings();
                assertEquals(new Selection(List.of("11"),"11"),updated.operations().get("relax"));
                assertEquals(new Selection(List.of("12"),"12"),updated.operations().get("spread"));
                assertThrows(ServiceException.class,() -> links.save(saved.settings(),1));
                assertThrows(ServiceException.class,() -> links.lockForChange(change,false));
                var add = new Change("relax",3);
                links.lockForChange(add,false);
                links.changeOperation(12,add,1);
                assertEquals("11",links.read().settings().operations().get("relax").defaultId());
                var remove = new Change("",4);
                links.lockForChange(remove,false);
                links.changeOperation(12,remove,1);
                assertEquals(new Selection(List.of("11"),"11"),links.read().settings().operations().get("relax"));
                links.save(new Settings(5,empty().operations()),1);
                ProductionBusinessLinks.checkUnlinked(jdbc,false,11);
                assertEquals(empty().operations(),links.read().settings().operations());
                verifyCatalog(jdbc,links);
            });
        } finally { RequestContextHolder.resetRequestAttributes(); }
    }

    /** 使用隔离表运行实际工序新增、编辑和查询。仅模拟请求身份，检查两个权限均经过校验。 */
    private void verifyCatalog(JdbcTemplate jdbc, ProductionBusinessLinks links) {
        var catalog = new ProductionCatalogController(jdbc,links);
        try (var login=mockStatic(LoginHelper.class); var permissions=mockStatic(StpUtil.class)) {
            login.when(LoginHelper::getUserId).thenReturn(1L);
            var create = new ProductionCatalogController.Input(null,"QA1","测试新工序","QA",1,"0","",false,1L,List.of(),new Change("relax",null));
            var created = catalog.create("operation",create).getData();
            permissions.verify(() -> StpUtil.checkPermission("system:config:list"));
            permissions.verify(() -> StpUtil.checkPermission("system:config:edit"));
            var id = (String)created.get("id");
            assertEquals("松布",created.get("businessName"));
            assertEquals(id,links.read().settings().operations().get("relax").defaultId());
            var data=links.read().settings();
            data.operations().put("relax",new Selection(List.of(),""));
            data.operations().put("spread",new Selection(List.of(id),id));
            links.save(data,1);
            var listed = catalog.list("operation","QA1",null,null).getData().getFirst();
            assertEquals("拉布",listed.get("businessName"));
            // 老窗口只改档案名称，不附带业务变更，保留参数页新选择。
            var edit = new ProductionCatalogController.Input(1,"QA1","测试改名","QA",1,"0","",false,1L,List.of(),null);
            assertEquals("拉布",catalog.update("operation",Long.valueOf(id),edit).getData().get("businessName"));
            var clear = new ProductionCatalogController.Input(2,"QA1","测试改名","QA",1,"1","",false,1L,List.of(),
                new Change("",(Integer)listed.get("linkRevision")));
            assertEquals("",catalog.update("operation",Long.valueOf(id),clear).getData().get("businessName"));
            assertEquals(empty().operations(),links.read().settings().operations());
        }
    }
}

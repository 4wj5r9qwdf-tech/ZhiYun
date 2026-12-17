/*
 * 文件版本：1.0.0
 * 文件用途：验证工艺要求结构化校验及 PostgreSQL 版本引用。
 * 功能目的：验证工艺要求结构化校验及 PostgreSQL 版本引用
 * 设计思路：常规用例校验业务规则；本机可选数据库用例在独立模式及回滚事务执行真实迁移和接口逻辑。
 * 实现方法：常规用例校验业务规则；本机可选数据库用例在独立模式及回滚事务执行真实迁移和接口逻辑。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：StyleRequirementController、StyleProcessPlanController、StyleRequirementRules。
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
 * 文件用途：验证工艺要求结构化校验及 PostgreSQL 版本引用。
 * 设计与实现：常规用例校验业务规则；本机可选数据库用例在独立模式及回滚事务执行真实迁移和接口逻辑。
 * 依赖：StyleRequirementController、StyleProcessPlanController、StyleRequirementRules。
 * 维护责任 JY，Codex 辅助，2026-12-15。测试范围见款式工艺要求功能任务。
 */
package org.dromara.web.controller;

import org.dromara.common.core.exception.ServiceException;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.StyleRequirementRules;
import org.dromara.web.service.StyleRequirementRules.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StyleRequirementTest {
    private static final Material CLOTH=new Material("F:10::3","10","","3","测试面布","","灰色","面布",true);
    private static final Hint HINT=new Hint("sew","领口要求","缝份 1 厘米","领口不得起皱");

    private static final Material LINING=new Material("F:11::","11","","","里布","","","里布",true);

    private static Entry control(String key,String state,BigDecimal hours,Material... materials) {
        return new Entry(key,"fabric","上衣静置",null,null,"分缸静置","","","view",List.of(),List.of(materials),state,hours,null,null,null,null);
    }

    private static Entry hint() {
        return new Entry("sew","hint","领口要求",null,null,"确认缝份","领口不得起皱","勿拉伸","first",List.of(),List.of(),null,null,null,null,null,null);
    }

    private static Entry firstPiece(BigDecimal quantity,List<String> dimensions) {
        return firstPiece(quantity,dimensions,"per_group");
    }

    private static Entry firstPiece(BigDecimal quantity,List<String> dimensions,String groupMode) {
        return new Entry("first-piece","first_piece","缝制首件确认","","","完整试做","检验合格","",
            "view",List.of(),List.of(),null,null,quantity,dimensions,groupMode,null);
    }

    private static Entry inspection(SewingInspection rule) {
        return new Entry("inspection","sewing_inspection","缝制巡检","","","检查领口","不得起皱","",
            "view",List.of(),List.of(),null,null,null,null,null,rule);
    }

    @Test
    void sewingInspectionRequiresPositiveDailyCountAndValidTargets() {
        var rule=new SewingInspection(BigDecimal.TWO,List.of("operation","garment"));
        var unordered=inspection(new SewingInspection(rule.minDaily(),List.of("garment","operation")));
        assertEquals(List.of(inspection(rule)),check(content(unordered),List.of(),true).get("entries"));
        for (var count:Arrays.asList(null,BigDecimal.ZERO,new BigDecimal("-1"),new BigDecimal("2.5"),new BigDecimal("2147483648"))) {
            assertThrows(ServiceException.class,()->check(content(inspection(new SewingInspection(count,rule.targets()))),List.of(),false));
        }
        for (List<String> targets:Arrays.asList(null,List.<String>of(),List.of("operation","operation"),List.of("fabric"),Arrays.asList("garment",null))) {
            assertThrows(ServiceException.class,()->check(content(inspection(new SewingInspection(rule.minDaily(),targets))),List.of(),true));
        }
        var version=new Version("91","9","测试单",1,"要求",List.of(inspection(rule)));
        assertThrows(ServiceException.class,()->StyleRequirementRules.resolve(version,List.of("inspection"),"sew"));
    }

    @Test
    void processPlanSnapshotsInspectionFromSelectedPublishedVersion() {
        var rules=mock(StyleRequirementRules.class);
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(),eq(1L))).thenReturn(List.of());
        var patrol=inspection(new SewingInspection(BigDecimal.TWO,List.of("operation","garment")));
        var version=new Version("91","9","测试要求",1,"要求",List.of(hint(),patrol));
        when(rules.requireVersion(1,91)).thenReturn(version);
        var plan=new StyleProcessPlanController(jdbc,mock(CategoryAccessService.class),rules);
        var input=new StyleProcessPlanController.Document("测试方案","","",List.of(),List.of(),91L);
        Map<String,Object> normalized=ReflectionTestUtils.invokeMethod(plan,"normalize",1L,input,false);
        assertNotNull(normalized);
        assertEquals(List.of(patrol),normalized.get("sewingInspectionRequirements"));
        assertEquals(List.of(),normalized.get("firstPieceRequirements"));
    }

    @Test
    void firstPieceAcceptsPositiveWholeQuantityAndCannotBeAttachedToAnOperation() {
        var rule=firstPiece(new BigDecimal("5"),List.of());
        assertEquals(List.of(rule),check(content(rule),List.of(),true).get("entries"));
        for (var value:Arrays.asList(null,BigDecimal.ZERO,new BigDecimal("-1"),new BigDecimal("2.5"),new BigDecimal("2147483648"))) {
            assertThrows(ServiceException.class,()->check(content(firstPiece(value,List.of())),List.of(),false));
        }
        var version=new Version("91","9","测试单",1,"要求",List.of(rule));
        assertThrows(ServiceException.class,()->StyleRequirementRules.resolve(version,List.of(rule.key()),"sew"));
        assertThrows(ServiceException.class,()->StyleRequirementRules.resolve(version,List.of(rule.key()),"relax"));
    }

    @Test
    void firstPieceDimensionsCanBeCombinedAndLegacyQuantityRemainsPerGroup() {
        var legacy=firstPiece(BigDecimal.TEN,null,null);
        assertEquals(List.of(firstPiece(BigDecimal.TEN,List.of())),check(content(legacy),List.of(),true).get("entries"));
        var combined=firstPiece(BigDecimal.TEN,List.of("size","po","color"));
        assertEquals(List.of(firstPiece(BigDecimal.TEN,List.of("po","color","size"))),
            check(content(combined),List.of(),true).get("entries"));
        for (var dimensions:List.of(List.of("operation"),List.of("color","color"),Arrays.asList("size",null))) {
            assertThrows(ServiceException.class,()->check(content(firstPiece(BigDecimal.TEN,dimensions)),List.of(),true));
        }
    }

    @Test
    void representativeGroupCanBeCombinedWithTrialDimensions() {
        var shared=firstPiece(BigDecimal.valueOf(2),List.of("po","color"),"shared");
        assertEquals(List.of(shared),check(content(shared),List.of(),true).get("entries"));
        var invalid=firstPiece(BigDecimal.valueOf(2),List.of(),"all_groups");
        assertThrows(ServiceException.class,()->check(content(invalid),List.of(),false));
    }

    private static Content content(Entry... rows) { return new Content("测试要求","",List.of(rows),null,null); }
    private static Map<String,Object> check(Content input,List<Material> materials,boolean publish) {
        return StyleRequirementRules.normalize(input,materials,publish,Map.of(),id->{throw new AssertionError();});
    }

    @Test
    void normalTipsAreIndependentOfBomAndControlsCanGroupMaterials() {
        assertDoesNotThrow(()->check(content(hint()),List.of(),true));
        var entries=(List<?>)check(content(hint(),control("a","required",BigDecimal.TEN,CLOTH,LINING)),List.of(CLOTH,LINING),true).get("entries");
        assertEquals(2,entries.size());
        assertEquals("sew",((Entry)entries.getFirst()).key());
        assertEquals(List.of(CLOTH,LINING),((Entry)entries.getLast()).materials());
        assertThrows(ServiceException.class,()->check(content(hint(),hint()),List.of(),true));
        assertThrows(ServiceException.class,()->check(content(control("a","skip",null,LINING)),List.of(CLOTH),false));
        assertThrows(ServiceException.class,()->check(content(control("a","skip",null,CLOTH),
            control("b","required",BigDecimal.TEN,CLOTH)),List.of(CLOTH),false));
    }

    @Test
    void publishRejectsUnknownStateMissingCoverageAndInvalidDuration() {
        assertThrows(ServiceException.class,()->check(content(),List.of(),true));
        assertThrows(ServiceException.class,()->check(content(control("a","skip",null,CLOTH)),List.of(CLOTH,LINING),true));
        assertThrows(ServiceException.class,()->check(content(control("a","pending",null,CLOTH)),List.of(CLOTH),true));
        for (var duration:Arrays.asList(null,BigDecimal.ZERO,new BigDecimal("-1"),new BigDecimal("24.011"),new BigDecimal("100000"))) {
            assertThrows(ServiceException.class,()->check(content(control("a","required",duration,CLOTH)),List.of(CLOTH),true));
        }
        assertDoesNotThrow(()->check(content(control("a","required",null,CLOTH)),List.of(CLOTH),false));
        var result=check(content(control("a","skip",BigDecimal.TEN,CLOTH)),List.of(CLOTH),true);
        assertNull(((Entry)((List<?>)result.get("entries")).getFirst()).hours());
    }

    @Test
    void refsRejectDuplicateUnknownAndWrongBusinessAction() {
        var entry=control("stable-control","required",BigDecimal.TEN,CLOTH);
        var version=new Version("91","9","测试单",1,"要求",List.of(entry,hint()));
        assertEquals(List.of(entry),StyleRequirementRules.resolve(version,List.of(entry.key()),"spread"));
        assertEquals(List.of(hint()),StyleRequirementRules.resolve(version,List.of("sew"),"sew"));
        assertThrows(ServiceException.class,()->StyleRequirementRules.resolve(version,List.of(entry.key()),"sew"));
        assertThrows(ServiceException.class,()->StyleRequirementRules.resolve(version,List.of(entry.key(),entry.key()),"relax"));
        assertThrows(ServiceException.class,()->StyleRequirementRules.resolve(version,List.of("other"),"relax"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_REQUIREMENT_TEST_DB",matches="1")
    void publishesAndKeepsHistoricalVersionAndExactReverseReference() throws Exception {
        var env=System.getenv();
        assertTrue(Set.of("localhost","127.0.0.1","::1").contains(env.get("DB_HOST")));
        var ds=new DriverManagerDataSource("jdbc:postgresql://"+env.get("DB_HOST")+":"+env.get("DB_PORT")+"/"+env.get("DB_NAME"),
            env.get("DB_USER"),env.get("DB_PASSWORD"));
        var jdbc=new JdbcTemplate(ds);
        var processSql=script("款式工艺方案_20261214.sql");
        var requirementSql=script("款式工艺要求_20261215.sql");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        try (var login=mockStatic(LoginHelper.class);var spring=mockStatic(SpringUtil.class)) {
            login.when(LoginHelper::getUserId).thenReturn(1L);
            spring.when(()->SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().build());
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx->{
                tx.setRollbackOnly();
                String schema="test_requirement_"+UUID.randomUUID().toString().replace("-","");
                jdbc.execute("CREATE SCHEMA "+schema);
                jdbc.execute("SET LOCAL search_path TO "+schema);
                fixture(jdbc);
                jdbc.execute(processSql);
                jdbc.execute(requirementSql);
                verifyFlow(jdbc);
            });
        } finally { RequestContextHolder.resetRequestAttributes(); }
    }

    private static String script(String file) throws Exception {
        // 权限块固定指向开发库 public。测试只执行隔离模式 DDL，权限由测试连接所有者提供。
        return Files.readString(Path.of("../../sql",file)).split("DO \\$\\$ DECLARE app_role")[0].replace("BEGIN;","");
    }

    private void fixture(JdbcTemplate jdbc) {
        jdbc.execute("""
            CREATE TABLE base_category(category_id bigint PRIMARY KEY);
            INSERT INTO base_category VALUES(1);
            CREATE TABLE rd_style(style_id bigint PRIMARY KEY,internal_code text,style_name text,category_id bigint,status text,production_mode text);
            CREATE TABLE rd_style_member(style_id bigint,child_id bigint);
            CREATE TABLE rd_style_bom(id bigint PRIMARY KEY,style_id bigint,bom_code text,version int,status text,rules jsonb,update_time timestamptz);
            CREATE TABLE biz_production_stage(id bigint PRIMARY KEY,name text,status text,sort_order integer);
            CREATE TABLE sys_oss(oss_id bigint PRIMARY KEY,file_name text,original_name text,create_by bigint,service text);
            INSERT INTO sys_oss VALUES (100,'rd-style/requirements/1/test.png','工艺图.png',1,'minio-private'),
                (101,'rd-style/requirements/2/other.png','其他.png',1,'minio-private');
            CREATE TABLE biz_production_operation(id bigint PRIMARY KEY);
            CREATE TABLE sys_menu(menu_id bigint PRIMARY KEY,parent_id bigint,menu_name text,order_num int,path text,
                component text,is_frame text,is_cache text,menu_type text,visible text,status text,perms text,icon text,create_time timestamptz);
            INSERT INTO rd_style VALUES(1,'QA-1','测试款',1,'0','single'),(2,'QA-2','测试另一款',1,'0','single');
            INSERT INTO sys_menu(menu_id,parent_id,path) VALUES(10,0,'rd');
            INSERT INTO biz_production_stage VALUES(1,'缝制','0',1);
            INSERT INTO biz_production_operation VALUES(2);
            INSERT INTO rd_style_bom VALUES(21,1,'QA-BOM',1,'released',
              '[{"rule":{"materialId":"10","childId":"1","materialColorId":"3"},"material":"测试面布","materialCategory":"物料 / 面布","materialColor":"灰色"},
                {"rule":{"materialId":"20","childId":"1"},"material":"测试辅料","materialCategory":"辅料"},
                {"rule":{"materialId":"30","childId":"2"},"material":"另一款用料","materialCategory":"面布"}]',now());
            """);
    }

    private void verifyFlow(JdbcTemplate jdbc) {
        var categories=new CategoryAccessService(jdbc) {
            @Override public Scope scope() { return new Scope("ALL",Set.of(),Set.of(),Set.of()); }
        };
        var rules=new StyleRequirementRules(jdbc);
        var controller=new StyleRequirementController(jdbc,categories,rules,mock(PrivateFileController.class));
        var bom=controller.materials(1L,21L).getData();
        assertEquals(2,bom.size());
        assertTrue(bom.getFirst().fabricCandidate());
        assertFalse(bom.get(1).fabricCandidate());
        // 旧版只读转换沿用旧键，修订和新建均使用有序条目，不因物料名称变化重编号。
        var old=Map.<String,Object>of("fabrics",List.of(new FabricSnapshot(CLOTH,"required",BigDecimal.TEN,"原说明")),"hints",List.of(HINT));
        assertEquals(List.of(CLOTH.key(),"sew"),StyleRequirementRules.entries(old).stream().map(Entry::key).toList());
        assertEquals("缝制",controller.stages().getData().getFirst().name());
        var content=content(control("relax-1","required",new BigDecimal("24"),CLOTH),firstPiece(new BigDecimal("5"),List.of("po","color","size"),"shared"),
            inspection(new SewingInspection(BigDecimal.TWO,List.of("operation","garment"))),
            new Entry("sew","hint","操作要点","1","伪造工段","说明","标准","注意","first",
                List.of(new Attachment("100","伪造图片","2")),List.of(),null,null,null,null,null,null));
        var foreign=content(new Entry("other","hint","外部附件",null,null,"说明","","","view",
            List.of(new Attachment("101","其他","2")),List.of(),null,null,null,null,null,null));
        assertThrows(ServiceException.class,()->controller.create(new StyleRequirementController.Input(1L,null,null,foreign)));
        var draft=controller.create(new StyleRequirementController.Input(1L,21L,null,content)).getData();
        long id=number(draft,"id"), version=number(draft,"versionId");
        assertThrows(ServiceException.class,()->rules.requireVersion(1L,version));
        controller.publish(id,version,new StyleRequirementController.Revision(1));
        assertThrows(ServiceException.class,()->rules.requireVersion(2L,version));
        var published=rules.requireVersion(1L,version);
        assertEquals(new BigDecimal("5"),published.entries().get(1).trialQuantity());
        assertEquals(List.of("po","color","size"),published.entries().get(1).trialDimensions());
        assertEquals("shared",published.entries().get(1).trialGroupMode());
        assertEquals(new SewingInspection(BigDecimal.TWO,List.of("operation","garment")),published.entries().get(2).sewingInspection());
        assertEquals("工艺图.png",published.entries().getLast().attachments().getFirst().fileName());
        assertEquals("缝制",published.entries().getLast().stageName());
        var entries=StyleRequirementRules.resolve(published,List.of("relax-1","sew"),"relax");

        // 使用正式的引用写入方法及正式版提示查询，不需要构造完整的工艺路线和权限会话。
        var plan=new StyleProcessPlanController(jdbc,categories,rules);
        long planId=jdbc.queryForObject("INSERT INTO rd_style_process_plan(style_id,created_by) VALUES (1,1) RETURNING id",Long.class);
        var doc=JsonUtils.parseMap(JsonUtils.toJsonString(Map.of("name","测试方案","requirementVersionId",published.id(),
            "nodes",List.of(Map.of("key","node-1","stageId","1","operationId","2","operationName","测试工序",
                "requirementKeys",List.of("relax-1","sew"),"requirements",entries),
                Map.of("key","spread-only","stageId","1","operationId","2","operationName","测试拉布",
                    "businessAction",Map.of("key","spread"),"requirements",List.of())))));
        long planVersion=jdbc.queryForObject("""
            INSERT INTO rd_style_process_version(plan_id,version_no,state,document,created_by,updated_by)
            VALUES (?,1,'published',?::jsonb,1,1) RETURNING id
            """,Long.class,planId,JsonUtils.toJsonString(doc));
        ReflectionTestUtils.invokeMethod(plan,"storeReferences",planVersion,doc);
        var usages=controller.references(id,version).getData();
        assertEquals(2,usages.size());
        assertEquals("node-1",usages.getFirst().get("nodeKey"));
        var newDraft=controller.revise(id).getData();
        long newVersion=number(newDraft,"versionId");
        var updated=content(control("relax-1","required",new BigDecimal("36"),CLOTH),hint());
        controller.save(id,newVersion,new StyleRequirementController.Input(1L,21L,1,updated));
        controller.publish(id,newVersion,new StyleRequirementController.Revision(2));
        assertTrue(controller.references(id,newVersion).getData().isEmpty());
        assertTrue(JsonUtils.toJsonString(plan.guidance(planId,planVersion,"node-1").getData()).contains("24"));
        var spread=plan.guidance(planId,planVersion,"spread-only").getData();
        assertTrue(((List<?>)spread.get("requirements")).isEmpty());
        var controls=(List<?>)spread.get("relaxationControls");
        assertEquals(1,controls.size());
        assertEquals(new BigDecimal("24"),((Entry)controls.getFirst()).hours());
        assertFalse(plan.guidance(planId,planVersion,"node-1").getData().containsKey("relaxationControls"));
        assertEquals(new BigDecimal("36"),rules.requireVersion(1,newVersion).entries().getFirst().hours());
        assertThrows(ServiceException.class,()->controller.save(id,version,new StyleRequirementController.Input(1L,21L,1,content)));
    }

    private static long number(Map<String,Object> row,String field) { return Long.parseLong(row.get(field).toString()); }
}

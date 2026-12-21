/*
 * 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.0.0
 * 文件用途：回归品牌编码、停用、档案关联和订单历史快照
 * 功能目的：回归品牌编码、停用、档案关联和订单历史快照。
 * 设计思路：真实 PostgreSQL 校验 FK、编码流水和跨档案引用，测试事务始终回滚。
 * 实现方法：本地开发库中调用控制器业务方法，替身仅负责当前身份、审计及无关 BOM 计算。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：品牌档案迁移、ZY_BRAND_TEST_DB 开关及本地 DB_* 配置。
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
 * 功能目的：回归品牌编码、停用、档案关联和订单历史快照。
 * 设计思路：真实 PostgreSQL 校验 FK、编码流水和跨档案引用，测试事务始终回滚。
 * 实现方法：本地开发库中调用控制器业务方法，替身仅负责当前身份、审计及无关 BOM 计算。
 * 依赖：品牌档案迁移、ZY_BRAND_TEST_DB 开关及本地 DB_* 配置。
 * 2026-12-17，JY（Codex 辅助）：回归只读品牌、停用和历史快照，测试自行创建单据资料。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import org.dromara.common.core.exception.ServiceException;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.CategoryAccessService;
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
import org.dromara.common.core.domain.R;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BrandReferenceContractTest {
    @Test
    @EnabledIfEnvironmentVariable(named="ZY_BRAND_TEST_DB",matches="1")
    void keepsOrderSnapshotAcrossRenameAndDisableAndChecksNewReferences() {
        var datasource = localDatasource();
        var jdbc = new JdbcTemplate(datasource);
        var categories = mock(CategoryAccessService.class);
        doAnswer(call -> {
            ((StringBuilder)call.getArgument(0)).append("TRUE");
            return null;
        }).when(categories).appendScope(any(),anyList(),anyString(),nullable(CategoryAccessService.Scope.class));
        var brands = new BrandController(jdbc,null,categories);
        var bom = mock(StyleBomController.class);
        var orders = new CustomerOrderController(jdbc,null,null,null,null,bom,null);

        try (var login=mockStatic(LoginHelper.class); var spring=mockStatic(SpringUtil.class);
             var permission=mockStatic(StpUtil.class); var audit=mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(-1L);
            spring.when(()->SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());

            new TransactionTemplate(new DataSourceTransactionManager(datasource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                String name = "【测试】品牌 "+UUID.randomUUID();
                // 自动编码和重复执行依赖自己的前缀，测试不依赖开发库当前的品牌规则。
                String prefix = "T"+UUID.randomUUID().toString().substring(0,7);
                brands.saveRule(new BrandController.CodeRule(true,prefix,4,1));
                String id = brands.create(new BrandController.Input("",name,"","",null,"0","")).getData();
                assertNotNull(id);
                var firstBrand = brands.list(name,"0").getData().getFirst();
                assertEquals(prefix+"0001", firstBrand.get("code"));
                assertEquals(id, brands.options().getData().stream()
                    .filter(option -> id.equals(option.get("value"))).findFirst().orElseThrow().get("value"));

                // 在回滚事务中创建一件独立测试款式，避免改动已有客户或款式。
                String code = "QA-BRAND-"+UUID.randomUUID();
                Long style = jdbc.queryForObject("""
                    INSERT INTO rd_style(style_id,internal_code,style_name,category_id,brand_id,production_mode,status,create_by)
                    VALUES (?, ?, ?, (SELECT category_id FROM base_category ORDER BY category_id LIMIT 1), ?, 'single','0',-1)
                    RETURNING style_id
                    """,Long.class,com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(),code,name,Long.valueOf(id));
                var key = UUID.randomUUID();
                var initial = line(key,style,null);
                // 旧单没有 brandId，详情回显当前款式品牌，显式留空和快照不受影响。
                var legacyLine = new LinkedHashMap<String,Object>(Map.of("styleId",style));
                var emptyLine = new LinkedHashMap<String,Object>(Map.of("styleId",style));
                emptyLine.put("brandId",null);
                var rows = List.<Map<String,Object>>of(new LinkedHashMap<>(Map.of(
                    "document",new LinkedHashMap<>(Map.of("pos",List.of(new LinkedHashMap<>(Map.of(
                        "lines",List.of(legacyLine,emptyLine)))))))));
                ReflectionTestUtils.invokeMethod(orders,"enrichOrderDisplayNames",rows,true);
                assertEquals(id,legacyLine.get("currentStyleBrandId"));
                assertEquals(name,legacyLine.get("currentStyleBrandName"));
                assertFalse(emptyLine.containsKey("currentStyleBrandId"));
                // 档案配套变化后，旧订单保存仍沿用自己的套装配套和每套件数。
                Long setStyle=jdbc.queryForObject("""
                    INSERT INTO rd_style(style_id,internal_code,style_name,category_id,brand_id,production_mode,status,create_by)
                    VALUES (?, ?, ?, (SELECT category_id FROM base_category ORDER BY category_id LIMIT 1), ?, 'combined','0',-1)
                    RETURNING style_id
                    """,Long.class,com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(),code+"-SET",name,Long.valueOf(id));
                UUID setKey=UUID.randomUUID();
                var oldConfiguration=List.of(Map.<String,Object>of("childId",style.toString(),"colorId","11","sizeId","21","quantity",2));
                var oldSet=new LinkedHashMap<String,Object>(Map.of("key",setKey.toString(),"styleId",setStyle.toString(),"setSpecId","71","configuration",oldConfiguration));
                var beforeSet=Map.<String,Object>of("document",Map.of("pos",List.of(Map.of("number","QA-SNAPSHOT-PO","lines",List.of(oldSet)))));
                var setLine=new CustomerOrderController.Line(setKey,setStyle,null,null,71L,5,null,null,null);
                assertEquals(oldConfiguration,snapshot(ReflectionTestUtils.<List<Map<String,Object>>>invokeMethod(
                    orders,"validate",List.of(new CustomerOrderController.Po("QA-SNAPSHOT-PO",null,null,null,null,null,null,
                        List.of(setLine),List.of(),null)),-1L,null,false,beforeSet)).get("configuration"));
                verify(bom).checkOrderSnapshotAccess(eq(setStyle),eq(oldConfiguration));
                verify(bom,never()).orderSelection(eq(setStyle),eq(71L),isNull(),isNull());
                var submitPo=new CustomerOrderController.Po("QA-SNAPSHOT-PO",LocalDate.now(),LocalDate.now(),null,"","",null,
                    List.of(setLine),List.of(new CustomerOrderController.Delivery(LocalDate.now(),"",Map.of(setKey,5),null)),null);
                when(bom.checkOrderSnapshotAccess(setStyle,oldConfiguration)).thenReturn(true);
                List<Map<String,Object>> submitted=ReflectionTestUtils.invokeMethod(orders,"validate",List.of(submitPo),-1L,null,true,beforeSet);
                assertEquals(oldConfiguration,snapshot(submitted).get("configuration"));
                verify(bom,times(2)).checkOrderSnapshotAccess(eq(setStyle),eq(oldConfiguration));
                var actualBom=new StyleBomController(jdbc,categories);
                when(categories.categoryAllowed(anyLong())).thenReturn(true);
                assertDoesNotThrow(()->actualBom.checkOrderSnapshotAccess(setStyle,oldConfiguration));
                when(categories.categoryAllowed(anyLong())).thenReturn(false);
                assertThrows(ServiceException.class,()->actualBom.checkOrderSnapshotAccess(setStyle,oldConfiguration));
                // 不完整的旧快照不能用当前档案悄悄补写。
                oldSet.remove("configuration");
                assertFalse(snapshot(ReflectionTestUtils.<List<Map<String,Object>>>invokeMethod(orders,"validate",
                    List.of(submitPo),-1L,null,false,beforeSet)).containsKey("configuration"));
                assertThrows(ServiceException.class,()->ReflectionTestUtils.invokeMethod(orders,"validate",
                    List.of(submitPo),-1L,null,true,beforeSet));
                var saved = validate(orders,initial,Map.of());
                assertEquals(name,snapshot(saved).get("brandName"));
                assertEquals(id,snapshot(saved).get("brandId"));
                assertThrows(ServiceException.class,()->brands.remove(Long.parseLong(id)));

                brands.update(Long.parseLong(id),new BrandController.Input(prefix+"0001",name+" 改名","Test","BRAND",null,"0","测试备注"));
                // 列表开关只变更状态。即使被款式引用也允许停用，并保留其它档案字段。
                assertEquals(200,brands.setStatus(Long.parseLong(id),new BrandController.StatusInput("1")).getCode());
                var disabled = brands.list(name,"1").getData().getFirst();
                assertEquals(name+" 改名",disabled.get("name"));
                assertEquals(prefix+"0001",disabled.get("code"));
                assertEquals("Test",disabled.get("englishName"));
                assertEquals("BRAND",disabled.get("mnemonicCode"));
                assertEquals("测试备注",disabled.get("remark"));
                assertThrows(ServiceException.class,()->brands.setStatus(Long.parseLong(id),new BrandController.StatusInput("2")));
                var document = Map.<String,Object>of("document",Map.of("pos",saved));
                assertEquals(name,snapshot(validate(orders,line(key,style,id),document)).get("brandName"));
                assertEquals(name,snapshot(validate(orders,initial,document)).get("brandName"));
                assertEquals(id,snapshot(validate(orders,line(key,style,""),document)).get("brandId"));
                assertEquals(name,snapshot(validate(orders,line(key,style,""),document)).get("brandName"));
                assertEquals(id,snapshot(validate(orders,line(UUID.randomUUID(),style,null),document)).get("brandId"));
                assertEquals(name+" 改名",snapshot(validate(orders,line(UUID.randomUUID(),style,"999999"),document)).get("brandName"));

                String imported = brands.importRow(new BrandController.Input("",name+" 导入","","",null,"0","")).getData();
                // 同一客户经营多个品牌；品牌侧只在具有客户权限时显示其名称。
                String customerName = name+" 客户";
                Long customer = jdbc.queryForObject("""
                    INSERT INTO customer_master(customer_name,sales_representative_id)
                    VALUES (?,?)
                    RETURNING customer_id
                    """, Long.class,customerName,OrderTestFixtures.salesperson(jdbc));
                jdbc.update("INSERT INTO biz_customer_brand(customer_id,brand_id) VALUES (?,?),(?,?)",
                    customer,Long.parseLong(id),customer,Long.parseLong(imported));
                assertFalse(brands.list(name,"1").getData().getFirst().containsKey("customerNames"));
                permission.when(()->StpUtil.hasPermission("system:customer:list")).thenReturn(true);
                assertEquals(customerName,brands.list(name,"1").getData().getFirst().get("customerNames"));
                assertEquals(2L,jdbc.queryForObject("SELECT count(*) FROM biz_customer_brand WHERE customer_id=?",Long.class,customer));
                jdbc.update("DELETE FROM biz_customer_brand WHERE customer_id=? AND brand_id=?",customer,Long.parseLong(imported));
                assertEquals(prefix+"0002",brands.export(name+" 导入","0").getData().getFirst().get("code"));
                assertEquals(200,brands.remove(Long.parseLong(imported)).getCode());
            });
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_BRAND_TEST_DB",matches="1")
    void savesCustomerMultipleBrandsAndReadsBothSidesAfterChanges() {
        var datasource = localDatasource();
        var jdbc = new JdbcTemplate(datasource);
        // 使用真实分类 SQL，逐项模拟当前人员可见范围，避免给现有账号加权限。
        var categories = spy(new CategoryAccessService(jdbc));
        doReturn(new CategoryAccessService.Scope("ALL",Set.of(),Set.of(),Set.of())).when(categories).scope();
        var brands = new BrandController(jdbc,null,categories);
        var customers = new CustomerController(jdbc,categories);
        var request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try (var login=mockStatic(LoginHelper.class); var permission=mockStatic(StpUtil.class);
             var audit=mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(-1L);
            permission.when(()->StpUtil.hasPermission("system:customer:list")).thenReturn(true);
            permission.when(()->StpUtil.hasPermission("system:customer:edit")).thenReturn(true);
            new TransactionTemplate(new DataSourceTransactionManager(datasource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                String suffix=UUID.randomUUID().toString().substring(0,8);
                String prefix="【测试】品牌双向验收 "+suffix;
                String nameA=prefix+" 甲",nameB=prefix+" 乙";
                String brandA=brands.create(new BrandController.Input("T"+suffix+"A",nameA,"","",null,"0","")).getData();
                String brandB=brands.create(new BrandController.Input("T"+suffix+"B",nameB,"","",null,"0","")).getData();
                Long sales = OrderTestFixtures.salesperson(jdbc);
                String name="【测试】多品牌客户 "+suffix,other="【测试】同品牌客户 "+suffix;
                var payload=new LinkedHashMap<String,Object>(Map.of(
                    "customer_name",name,"sales_representative_id",sales,"brandIds",List.of(brandA,brandB,brandA)));
                var added=customers.add(payload);
                assertEquals(200,added.getCode(),added.getMsg());
                Long customerId=added.getData();
                var second=customers.add(Map.of("customer_name",other,"sales_representative_id",sales,"brandIds",List.of(brandA)));
                assertEquals(200,second.getCode(),second.getMsg());

                assertEquals(List.of(brandA,brandB),customers.detail(customerId).getData().get("brandIds"));
                var listed=(List<?>)customers.list(name,"",null,null,null,null,1,20).getData().get("rows");
                assertEquals(nameA+"、"+nameB,((Map<?,?>)listed.getFirst()).get("brand_names"));
                String both=brands.list(nameA,"").getData().getFirst().get("customerNames").toString();
                assertTrue(both.contains(name) && both.contains(other));
                assertEquals(name,brands.list(nameB,"").getData().getFirst().get("customerNames"));
                assertTrue(request.getAttribute("zhiyun.audit").toString().contains("经营品牌"));

                // 停用品牌可保留现有关系，却不能成为新客户的经营品牌。
                brands.setStatus(Long.parseLong(brandB),new BrandController.StatusInput("1"));
                payload.remove("brandIds");
                assertEquals(200,customers.edit(customerId,payload).getCode());
                assertEquals(List.of(brandA,brandB),customers.detail(customerId).getData().get("brandIds"));
                payload.put("brandIds",List.of(brandB));
                assertEquals(200,customers.edit(customerId,payload).getCode());
                assertEquals(List.of(brandB),customers.detail(customerId).getData().get("brandIds"));
                assertEquals(other,brands.list(nameA,"").getData().getFirst().get("customerNames"));
                assertThrows(ServiceException.class,()->customers.edit(second.getData(),
                    Map.of("customer_name",other,"sales_representative_id",sales,"brandIds",List.of(brandA,brandB))));

                doReturn(new CategoryAccessService.Scope("NONE",Set.of(),Set.of(),Set.of())).when(categories).scope();
                assertNull(brands.list(nameB,"").getData().getFirst().get("customerNames"));
                doReturn(new CategoryAccessService.Scope("ALL",Set.of(),Set.of(),Set.of())).when(categories).scope();
                payload.put("brandIds",List.of());
                assertEquals(200,customers.edit(customerId,payload).getCode());
                assertEquals(List.of(),customers.detail(customerId).getData().get("brandIds"));
                assertNull(brands.list(nameB,"").getData().getFirst().get("customerNames"));
            });
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private DriverManagerDataSource localDatasource() {
        var env=System.getenv();
        assertTrue(Set.of("localhost","127.0.0.1","::1").contains(env.get("DB_HOST")));
        return new DriverManagerDataSource("jdbc:postgresql://"+env.get("DB_HOST")+":"+env.get("DB_PORT")+"/"+env.get("DB_NAME"),
            env.get("DB_USER"),env.get("DB_PASSWORD"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_BRAND_TEST_DB",matches="1")
    void storesBrandsOnSingleStylesAndSetsAndKeepsDisabledReferences() {
        var datasource = localDatasource();
        var jdbc = new JdbcTemplate(datasource);
        var categories = mock(CategoryAccessService.class);
        when(categories.categoryAllowed(anyLong())).thenReturn(true);
        when(categories.categoryIsActive(anyLong())).thenReturn(true);
        doAnswer(call -> {
            ((StringBuilder) call.getArgument(0)).append("TRUE");
            return null;
        }).when(categories).appendScope(any(), anyList(), anyString(), nullable(CategoryAccessService.Scope.class));
        var brands = new BrandController(jdbc, null, categories);
        var styles = new StyleController(jdbc, categories, null);
        try (var login = mockStatic(LoginHelper.class); var audit = mockStatic(BusinessAudit.class);
             var spring = mockStatic(SpringUtil.class); var permission = mockStatic(StpUtil.class)) {
            login.when(LoginHelper::getUserId).thenReturn(-1L);
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            new TransactionTemplate(new DataSourceTransactionManager(datasource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                String suffix = UUID.randomUUID().toString().substring(0, 8);
                String firstName = "【测试】款式品牌甲 " + suffix;
                String secondName = "【测试】款式品牌乙 " + suffix;
                String first = brands.create(new BrandController.Input("T" + suffix + "A", firstName, "", "", null, "0", "")).getData();
                String second = brands.create(new BrandController.Input("T" + suffix + "B", secondName, "", "", null, "0", "")).getData();
                Long category = jdbc.queryForObject("SELECT category_id FROM base_category ORDER BY category_id LIMIT 1", Long.class);
                String singleCode = "QA-ST-BRAND-" + suffix;
                long single = Long.parseLong(styles.create(styleInput(singleCode, category, first, List.of())).getData());
                String setCode = "QA-SET-BRAND-" + suffix;
                var members = List.of(new StyleController.Member(single, "上衣", 1));
                long set = Long.parseLong(styles.create(styleInput(setCode, category, second, members)).getData());

                assertEquals(firstName, styleRow(styles, single).get("brandName"));
                assertEquals(second, styleRow(styles, set).get("brandId"));
                assertEquals(secondName, styleRow(styles, set).get("brandName"));
                assertThrows(ServiceException.class, () -> brands.remove(Long.parseLong(first)));
                assertEquals(200, styles.update(set, styleInput(setCode, category, first, members)).getCode());
                assertEquals(firstName, styleRow(styles, set).get("brandName"));
                assertEquals(200, styles.update(set, styleInput(setCode, category, second, members)).getCode());

                // 停用后，保留套装既有关联。单款尝试新关联该品牌时由服务端拒绝。
                brands.setStatus(Long.parseLong(second), new BrandController.StatusInput("1"));
                assertEquals(200, styles.update(set, styleInput(setCode, category, second, members)).getCode());
                assertEquals(secondName, styleRow(styles, set).get("brandName"));
                assertThrows(ServiceException.class,
                    () -> styles.update(single, styleInput(singleCode, category, second, List.of())));
                assertEquals(first, styleRow(styles, single).get("brandId"));
                assertEquals(200, styles.update(set, styleInput(setCode, category, "", members)).getCode());
                assertNull(styleRow(styles, set).get("brandId"));
            });
        }
    }

    private StyleController.StyleInput styleInput(String code, Long category, String brand, List<StyleController.Member> members) {
        boolean single = members.isEmpty();
        return new StyleController.StyleInput(code, "【测试】款式品牌关联", null, category, "", "", null, "", null,
            single ? "single" : "combined", false, members, single ? new ArrayList<>() : null, single ? new ArrayList<>() : null,
            single ? List.of() : null, null, null, null, brand);
    }

    private Map<String, Object> styleRow(StyleController styles, long id) {
        return styles.list().getData().stream()
            .filter(row -> Long.toString(id).equals(row.get("id"))).findFirst().orElseThrow();
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_BRAND_TEST_DB",matches="1")
    void savesStyleBrandAndPreservesExistingOrderSnapshots() {
        var datasource = localDatasource();
        var jdbc = new JdbcTemplate(datasource);
        var brands = new BrandController(jdbc, null, null);
        var bom = mock(StyleBomController.class);
        var orders = new CustomerOrderController(jdbc, null, null, null, null, bom, null);
        try (var login = mockStatic(LoginHelper.class); var permission = mockStatic(StpUtil.class);
             var spring = mockStatic(SpringUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(-1L);
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            new TransactionTemplate(new DataSourceTransactionManager(datasource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                String suffix = UUID.randomUUID().toString().substring(0, 8);
                String firstName = "【测试】下单默认品牌 " + suffix;
                String manualName = "【测试】录单改选品牌 " + suffix;
                String first = brands.create(new BrandController.Input("Q" + suffix + "A", firstName, "", "", null, "0", "")).getData();
                String manual = brands.create(new BrandController.Input("Q" + suffix + "B", manualName, "", "", null, "0", "")).getData();
                Long style = jdbc.queryForObject("""
                    INSERT INTO rd_style(style_id,internal_code,style_name,category_id,brand_id,production_mode,status,create_by)
                    VALUES (?, ?, ?, (SELECT category_id FROM base_category ORDER BY category_id LIMIT 1), ?, 'single','0',-1)
                    RETURNING style_id
                    """, Long.class, com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(),
                    "QA-ORDER-STYLE-" + suffix, "【测试】客户订单选款", Long.parseLong(first));
                when(bom.context(style)).thenReturn(R.ok(Map.of("parts", List.of(), "specs", List.of())));
                assertEquals(Map.of("value", first, "label", firstName), orders.style(style).getData().get("defaultBrand"));

                Long sales = OrderTestFixtures.salesperson(jdbc);
                Long company = OrderTestFixtures.company(jdbc);
                Long customer = jdbc.queryForObject("""
                    INSERT INTO customer_master(customer_name,sales_representative_id) VALUES (?,?) RETURNING customer_id
                    """, Long.class, "【测试】订单品牌客户 " + suffix, sales);
                // 在回滚事务中实际保存并重开一张套装测试订单，再模拟套装档案配码变化。
                Long setStyle=jdbc.queryForObject("""
                    INSERT INTO rd_style(style_id,internal_code,style_name,category_id,brand_id,production_mode,status,create_by)
                    VALUES (?, ?, ?, (SELECT category_id FROM base_category ORDER BY category_id LIMIT 1), ?, 'combined','0',-1)
                    RETURNING style_id
                    """,Long.class,com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(),"QA-SET-"+suffix,"【测试】套装",Long.valueOf(first));
                UUID setKey=UUID.randomUUID();
                var setLine=new CustomerOrderController.Line(setKey,setStyle,null,null,71L,10,null,null,null);
                var setDelivery=new CustomerOrderController.Delivery(LocalDate.now(),"",Map.of(setKey,4),null);
                var setPo=new CustomerOrderController.Po("QA-SET-PO-"+suffix,LocalDate.now(),LocalDate.now(),null,"","",null,List.of(setLine),List.of(setDelivery),null);
                String setOrderNo="QA-SET-ORDER-"+suffix;
                var setInput=new CustomerOrderController.Input(null,null,setOrderNo,null,customer,company,sales,null,LocalDate.now(),"","","","customer",List.of(setPo),Map.of(),null);
                when(bom.orderSelection(setStyle,71L,null,null)).thenReturn(List.of(new StyleBomController.Selection(style,11L,21L,2)));
                var setSaved=orders.save(setInput).getData();
                long setOrderId=Long.parseLong(setSaved.get("id").toString());
                var setBefore=orders.detail(setOrderId).getData();
                var originalConfiguration=orderLine(setBefore).get("configuration");
                when(bom.orderSelection(setStyle,71L,null,null)).thenReturn(List.of(new StyleBomController.Selection(style,12L,22L,1)));
                var setEdit=new CustomerOrderController.Input(setOrderId,((Number)setBefore.get("revision")).intValue(),setOrderNo,null,customer,company,sales,null,LocalDate.now(),"","","","customer",List.of(setPo),Map.of(),null);
                orders.save(setEdit);
                var setAfter=orders.detail(setOrderId).getData();
                assertEquals(originalConfiguration,orderLine(setAfter).get("configuration"));
                var savedSetPos=(List<?>)((Map<?,?>)setAfter.get("document")).get("pos");
                var savedDeliveries=(List<?>)((Map<?,?>)savedSetPos.getFirst()).get("deliveries");
                assertEquals(4,((Map<?,?>)((Map<?,?>)savedDeliveries.getFirst()).get("allocations")).get(setKey.toString()));
                UUID key = UUID.randomUUID();
                String orderNo = "QA-ORDER-BRAND-" + suffix;
                var saved = orders.save(orderInput(null, null, orderNo, customer, company, sales, line(key, style, null))).getData();
                long id = Long.parseLong(saved.get("id").toString());
                var reopened = orders.detail(id).getData();
                assertEquals(first, orderLine(reopened).get("brandId"));
                assertEquals(firstName, orderLine(reopened).get("brandName"));

                int revision = ((Number) reopened.get("revision")).intValue();
                // 仅限套装时拒绝新独立单，原单原规格仍可维护。
                jdbc.update("UPDATE rd_style SET set_only=true WHERE style_id=?",style);
                assertThrows(ServiceException.class, () -> orders.save(orderInput(null, null, "QA-ONLY-"+suffix,
                    customer, company, sales, line(UUID.randomUUID(),style,null))));
                orders.save(orderInput(id, revision, orderNo, customer, company, sales, line(key, style, manual)));
                jdbc.update("UPDATE rd_style SET set_only=false WHERE style_id=?",style);
                // 客户端不能改选品牌；款式换牌、品牌改名后旧行仍显示原快照。
                jdbc.update("UPDATE rd_style SET brand_id=? WHERE style_id=?",Long.parseLong(manual),style);
                brands.update(Long.parseLong(first), new BrandController.Input("Q" + suffix + "A", firstName + "改名", "", "", null, "0", ""));
                reopened = orders.detail(id).getData();
                assertEquals(first, orderLine(reopened).get("brandId"));
                assertEquals(firstName, orderLine(reopened).get("brandName"));
                assertNull(orderLine(reopened).get("currentStyleBrandName"));

                revision = ((Number) reopened.get("revision")).intValue();
                var unchanged = orders.save(orderInput(id, revision, orderNo, customer, company, sales, line(key, style, ""))).getData();
                assertEquals(first,orderLine(unchanged).get("brandId"));
                assertEquals(firstName,orderLine(unchanged).get("brandName"));
                // 另一条新明细使用保存时的当前款式品牌，即使请求试图指定其他品牌。
                var newLine = validate(orders,line(UUID.randomUUID(),style,first),Map.of());
                assertEquals(manual,snapshot(newLine).get("brandId"));
                assertEquals(manualName,snapshot(newLine).get("brandName"));
                jdbc.update("UPDATE rd_style SET brand_id=NULL WHERE style_id=?",style);
                var noBrand=validate(orders,line(UUID.randomUUID(),style,first),Map.of());
                assertNull(snapshot(noBrand).get("brandId"));
                assertNull(snapshot(noBrand).get("brandName"));
                jdbc.update("UPDATE rd_style SET brand_id=? WHERE style_id=?",Long.parseLong(manual),style);
                // 模拟已有订单曾经明确留空；继续编辑不能用款式当前品牌覆盖。
                jdbc.update("UPDATE biz_customer_order SET document=jsonb_set(jsonb_set(document,'{pos,0,lines,0,brandId}','null'::jsonb),'{pos,0,lines,0,brandName}','null'::jsonb) WHERE id=?",id);
                reopened=orders.detail(id).getData();
                revision=((Number) reopened.get("revision")).intValue();
                var cleared=orders.save(orderInput(id,revision,orderNo,customer,company,sales,line(key,style,manual))).getData();
                assertNull(orderLine(cleared).get("brandId"));
                assertNull(orderLine(cleared).get("brandName"));
                assertNull(orderLine(orders.detail(id).getData()).get("brandName"));
                // 已保存的旧数据可能残留品牌名称，读取时屏蔽该名称，并保留原始订单版本。
                jdbc.update("""
                    UPDATE biz_customer_order SET document=jsonb_set(document,'{pos,0,lines,0,brandName}',to_jsonb(?::text)) WHERE id=?
                    """, manualName, id);
                assertNull(orderLine(orders.detail(id).getData()).get("brandName"));
                assertNull(orderLine(orders.detail(id).getData()).get("currentStyleBrandName"));

                // 模拟品牌字段接入前创建的旧单。普通编辑不应把未记录品牌变成明确留空。
                jdbc.update("UPDATE biz_customer_order SET document=document #- '{pos,0,lines,0,brandName}' #- '{pos,0,lines,0,brandId}' WHERE id=?", id);
                var legacy = orders.detail(id).getData();
                assertEquals(manualName, orderLine(legacy).get("currentStyleBrandName"));
                assertFalse(orderLine(legacy).containsKey("brandId"));
                revision = ((Number) legacy.get("revision")).intValue();
                orders.save(orderInput(id, revision, orderNo, customer, company, sales, line(key, style, null)));
                jdbc.update("UPDATE biz_customer_order SET status='approved' WHERE id=?", id);
                var approved = orders.detail(id).getData();
                assertEquals(manualName, orderLine(approved).get("currentStyleBrandName"));
                assertFalse(orderLine(approved).containsKey("brandId"));
                assertFalse(Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT jsonb_exists(document #> '{pos,0,lines,0}', 'currentStyleBrandName') FROM biz_customer_order WHERE id=?
                    """, Boolean.class, id)));
                brands.setStatus(Long.parseLong(manual), new BrandController.StatusInput("1"));
                assertEquals(manualName,orderLine(orders.detail(id).getData()).get("currentStyleBrandName"));
                assertEquals(Map.of("value",manual,"label",manualName),orders.style(style).getData().get("defaultBrand"));
                assertEquals(manualName,snapshot(validate(orders,line(UUID.randomUUID(),style,""),Map.of())).get("brandName"));
            });
        }
    }

    private CustomerOrderController.Input orderInput(Long id, Integer revision, String number, Long customer, Long company,
                                                      Long sales, CustomerOrderController.Line line) {
        var po = new CustomerOrderController.Po(number + "-PO", LocalDate.now(), null, null, null, null,
            null, List.of(line), List.of(), null);
        return new CustomerOrderController.Input(id, revision, number, null, customer, company, sales, null,
            LocalDate.now(), "", "", "", "customer", List.of(po), Map.of(), null);
    }

    @SuppressWarnings("unchecked")
    private Map<?, ?> orderLine(Map<String, Object> order) {
        return snapshot((List<Map<String, Object>>) ((Map<?, ?>) order.get("document")).get("pos"));
    }

    private CustomerOrderController.Line line(UUID key,Long style,String brand) {
        return new CustomerOrderController.Line(key,style,null,null,null,1,null,null,brand);
    }

    private List<Map<String,Object>> validate(CustomerOrderController controller,CustomerOrderController.Line line,Map<String,Object> before) {
        var po = new CustomerOrderController.Po("QA-BRAND",null,null,null,null,null,null,List.of(line),List.of(),null);
        return ReflectionTestUtils.invokeMethod(controller,"validate",List.of(po),-1L,null,false,before);
    }

    private Map<?,?> snapshot(List<Map<String,Object>> pos) {
        return (Map<?,?>)((List<?>)pos.getFirst().get("lines")).getFirst();
    }
}

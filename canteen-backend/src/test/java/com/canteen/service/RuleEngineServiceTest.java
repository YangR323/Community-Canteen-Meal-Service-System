package com.canteen.service;

import com.canteen.common.BizException;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Resident;
import com.canteen.mapper.NutritionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 不依赖 Spring 容器的规则引擎单元测试。 */
class RuleEngineServiceTest {

    private RuleEngineService ruleEngine;

    @BeforeEach
    void setUp() {
        NutritionMapper nutritionMapper = Mockito.mock(NutritionMapper.class);
        when(nutritionMapper.selectList(any())).thenReturn(new ArrayList<>());
        ruleEngine = new RuleEngineService(nutritionMapper);
    }

    private Dish dish(String name, String tabooTags, String cost) {
        Dish d = new Dish();
        d.setDishName(name);
        d.setTabooTags(tabooTags);
        d.setUnitCost(new BigDecimal(cost));
        return d;
    }

    @Test
    void splitHandlesChineseAndEnglishSeparators() {
        List<String> parts = ruleEngine.split("花生，虾、牛奶,鸡蛋 ");
        assertEquals(List.of("花生", "虾", "牛奶", "鸡蛋"), parts);
        assertTrue(ruleEngine.split("").isEmpty());
        assertTrue(ruleEngine.split(null).isEmpty());
    }

    @Test
    void totalCostSumsDishesAndIgnoresNull() {
        List<Dish> list = List.of(dish("A", "", "2.50"), dish("B", "", "3.00"));
        assertEquals(0, new BigDecimal("5.50").compareTo(ruleEngine.totalCost(list)));
        assertEquals(0, BigDecimal.ZERO.compareTo(ruleEngine.totalCost(null)));
    }

    @Test
    void checkRejectsEmptyDishList() {
        assertEquals("配餐组合不能为空", ruleEngine.check((Resident) null, null, List.of()));
    }

    @Test
    void assertPublishableRequiresNutritionistConfirmationForSpecialTag() {
        HealthTag tag = new HealthTag();
        tag.setTagName("糖尿病");
        tag.setNeedNutritionistConfirm(1);
        BizException ex = assertThrows(BizException.class,
                () -> ruleEngine.assertPublishable(tag, "WAIT_CONFIRM", "营养师A", "同意"));
        assertEquals(400, ex.getCode());
        // 已确认但缺少确认意见
        assertThrows(BizException.class,
                () -> ruleEngine.assertPublishable(tag, "CONFIRMED", "营养师A", ""));
        // 已确认且有意见可发布
        assertDoesNotThrow(() -> ruleEngine.assertPublishable(tag, "CONFIRMED", "营养师A", "同意"));
        // 所有标签都必须确认后才能发布，普通标签不强制确认意见
        HealthTag normal = new HealthTag();
        normal.setTagName("普通");
        normal.setNeedNutritionistConfirm(0);
        assertThrows(BizException.class,
                () -> ruleEngine.assertPublishable(normal, "WAIT_CONFIRM", "营养师A", "同意"));
        assertDoesNotThrow(() -> ruleEngine.assertPublishable(normal, "CONFIRMED", "营养师A", ""));
    }

    @Test
    void initialStatusRespectsConfirmationFlag() {
        HealthTag special = new HealthTag();
        special.setNeedNutritionistConfirm(1);
        assertEquals("WAIT_CONFIRM", ruleEngine.initialStatus(special));
        HealthTag normal = new HealthTag();
        normal.setNeedNutritionistConfirm(0);
        assertEquals("WAIT_CONFIRM", ruleEngine.initialStatus(normal));
        assertEquals("WAIT_CONFIRM", ruleEngine.initialStatus(null));
    }

    @Test
    void assertOkPassesOnlyWhenOk() {
        assertDoesNotThrow(() -> ruleEngine.assertOk("OK"));
        BizException ex = assertThrows(BizException.class, () -> ruleEngine.assertOk("热量不足"));
        assertEquals("热量不足", ex.getMessage());
    }

    @Test
    void checkRejectsTagForbiddenIngredient() {
        HealthTag tag = new HealthTag();
        tag.setTagName("海鲜过敏");
        tag.setForbiddenIngredients("虾、花生");
        tag.setNeedNutritionistConfirm(1);
        List<Dish> dishes = List.of(dish("清炒时蔬", "", "3.00"), dish("油焖大虾", "虾", "8.00"));
        String result = ruleEngine.check(null, tag, dishes);
        assertNotNull(result);
        assertNotEquals("OK", result);
    }
}

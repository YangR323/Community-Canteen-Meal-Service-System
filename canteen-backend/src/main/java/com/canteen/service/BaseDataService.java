package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.canteen.common.BizException;
import com.canteen.common.ExcelUtil;
import com.canteen.common.PageUtil;
import com.canteen.common.PendingAuditContext;
import com.canteen.dto.PageVO;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Nutrition;
import com.canteen.entity.Resident;
import com.canteen.mapper.DishMapper;
import com.canteen.mapper.HealthTagMapper;
import com.canteen.mapper.NutritionMapper;
import com.canteen.mapper.ResidentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * 基础数据：居民、健康标签、菜品与营养成分；支持条件分页、重复校验、停用与 Excel 导入导出。
 */
@Service
@RequiredArgsConstructor
public class BaseDataService {

    private final ResidentMapper residentMapper;
    private final HealthTagMapper healthTagMapper;
    private final DishMapper dishMapper;
    private final NutritionMapper nutritionMapper;

    // ---------------- 居民 ----------------

    public PageVO<Resident> pageResidents(String keyword, Integer status, Integer page, Integer size) {
        LambdaQueryWrapper<Resident> q = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            q.and(w -> w.like(Resident::getName, keyword)
                    .or().like(Resident::getPhone, keyword)
                    .or().like(Resident::getOrgName, keyword));
        }
        if (status != null) {
            q.eq(Resident::getStatus, status);
        }
        q.orderByDesc(Resident::getId);
        IPage<Resident> rs = residentMapper.selectPage(PageUtil.of(page, size), q);
        return PageUtil.vo(rs);
    }

    public List<Resident> listResidents(String keyword, Integer status) {
        return pageResidents(keyword, status, 1, 500).getList();
    }

    public Resident getResident(Long id) {
        return residentMapper.selectById(id);
    }

    public Resident saveResident(Resident r) {
        if (r.getName() == null || r.getName().isBlank() || r.getPhone() == null || r.getPhone().isBlank()) {
            throw new BizException(400, "姓名和手机号不能为空");
        }
        Resident dup = residentMapper.selectOne(new LambdaQueryWrapper<Resident>()
                .eq(Resident::getPhone, r.getPhone()));
        if (dup != null && !dup.getId().equals(r.getId())) {
            throw new BizException(409, "手机号已存在：" + r.getPhone());
        }
        if (r.getId() == null) {
            r.setStatus(r.getStatus() == null ? 1 : r.getStatus());
            if (r.getSpecialPopulation() == null) {
                r.setSpecialPopulation(0);
            }
            residentMapper.insert(r);
            PendingAuditContext.record(r.getId(), "CreateResident", "EXIST", "CREATED", "", "", "新增居民：" + r.getName());
        } else {
            Resident old = residentMapper.selectById(r.getId());
            if (old == null) {
                throw new BizException(404, "居民不存在");
            }
            residentMapper.updateById(r);
            PendingAuditContext.record(r.getId(), "UpdateResident", String.valueOf(old.getStatus()), String.valueOf(r.getStatus()), "", "", "修改居民：" + r.getName());
        }
        return residentMapper.selectById(r.getId());
    }

    public void deleteResident(Long id) {
        Resident old = residentMapper.selectById(id);
        if (old == null) {
            throw new BizException(404, "居民不存在");
        }
        residentMapper.deleteById(id);
        PendingAuditContext.record(id, "DeleteResident", "EXIST", "DELETED", "", "", "删除居民：" + id);
    }

    @Transactional
    public void batchResidents(List<Resident> residents) {
        for (Resident r : residents) {
            saveResident(r);
        }
    }

    public boolean phoneExists(String phone) {
        return residentMapper.selectCount(new LambdaQueryWrapper<Resident>().eq(Resident::getPhone, phone)) > 0;
    }

    public boolean tagCodeExists(String tagCode) {
        return healthTagMapper.selectCount(new LambdaQueryWrapper<HealthTag>().eq(HealthTag::getTagCode, tagCode)) > 0;
    }

    public boolean dishNameExists(String dishName) {
        return dishMapper.selectCount(new LambdaQueryWrapper<Dish>().eq(Dish::getDishName, dishName)) > 0;
    }

    public boolean dishIdExists(Long dishId) {
        return dishMapper.selectById(dishId) != null;
    }

    // ---------------- 健康标签 ----------------

    public PageVO<HealthTag> pageTags(String keyword, Integer status, Integer page, Integer size) {
        LambdaQueryWrapper<HealthTag> q = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            q.and(w -> w.like(HealthTag::getTagName, keyword).or().like(HealthTag::getTagCode, keyword));
        }
        if (status != null) {
            q.eq(HealthTag::getStatus, status);
        }
        q.orderByAsc(HealthTag::getId);
        return PageUtil.vo(healthTagMapper.selectPage(PageUtil.of(page, size), q));
    }

    public List<HealthTag> listTags() {
        return healthTagMapper.selectList(new LambdaQueryWrapper<HealthTag>().orderByAsc(HealthTag::getId));
    }

    public HealthTag saveTag(HealthTag tag) {
        if (tag.getTagCode() == null || tag.getTagCode().isBlank()
                || tag.getTagName() == null || tag.getTagName().isBlank()) {
            throw new BizException(400, "标签编码和名称不能为空");
        }
        HealthTag dup = healthTagMapper.selectOne(new LambdaQueryWrapper<HealthTag>()
                .eq(HealthTag::getTagCode, tag.getTagCode()));
        if (dup != null && !dup.getId().equals(tag.getId())) {
            throw new BizException(409, "标签编码已存在：" + tag.getTagCode());
        }
        if (tag.getMinKcal() != null && tag.getMinKcal().signum() < 0
                || tag.getMaxKcal() != null && tag.getMaxKcal().signum() < 0) {
            throw new BizException(400, "热量范围不能为负数");
        }
        if (tag.getMinKcal() != null && tag.getMaxKcal() != null
                && tag.getMinKcal().compareTo(tag.getMaxKcal()) > 0) {
            throw new BizException(400, "最低热量不能大于最高热量");
        }
        validateNutrientLimit("蛋白质", tag.getMinProtein(), tag.getMaxProtein());
        validateNutrientLimit("脂肪", tag.getMinFat(), tag.getMaxFat());
        validateNutrientLimit("碳水化合物", tag.getMinCarb(), tag.getMaxCarb());
        validateNutrientLimit("钠", tag.getMinSodium(), tag.getMaxSodium());
        validateNutrientLimit("膳食纤维", tag.getMinFiber(), tag.getMaxFiber());
        if (tag.getId() == null) {
            tag.setStatus(tag.getStatus() == null ? 1 : tag.getStatus());
            healthTagMapper.insert(tag);
            PendingAuditContext.record(tag.getId(), "CreateTag", "EXIST", "CREATED", "", "", "新增健康标签：" + tag.getTagName());
        } else {
            HealthTag old = healthTagMapper.selectById(tag.getId());
            if (old == null) {
                throw new BizException(404, "标签不存在");
            }
            healthTagMapper.updateById(tag);
            PendingAuditContext.record(tag.getId(), "UpdateTag", String.valueOf(old.getStatus()), String.valueOf(tag.getStatus()), "", "", "修改健康标签：" + tag.getTagName());
        }
        return healthTagMapper.selectById(tag.getId());
    }

    private void validateNutrientLimit(String label, BigDecimal min, BigDecimal max) {
        if (min != null && min.signum() < 0 || max != null && max.signum() < 0) {
            throw new BizException(400, label + "限制不能为负数");
        }
        if (min != null && max != null && min.compareTo(max) > 0) {
            throw new BizException(400, label + "下限不能大于上限");
        }
    }

    /** 仅切换启停状态，不覆盖其它字段。 */
    public HealthTag toggleTagStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(400, "状态只能是 0 或 1");
        }
        HealthTag old = healthTagMapper.selectById(id);
        if (old == null) {
            throw new BizException(404, "标签不存在");
        }
        old.setStatus(status);
        healthTagMapper.updateById(old);
        PendingAuditContext.record(id, "TagStatus", String.valueOf(1 - status), String.valueOf(status), "", "", "标签启停：" + id + " → " + status);
        return old;
    }

    // ---------------- 菜品与营养成分 ----------------

    public PageVO<Dish> pageDishes(String keyword, String category, Integer status, Integer page, Integer size) {
        LambdaQueryWrapper<Dish> q = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            q.and(w -> w.like(Dish::getDishName, keyword).or().like(Dish::getIngredients, keyword));
        }
        if (category != null && !category.isBlank()) {
            q.eq(Dish::getCategory, category);
        }
        if (status != null) {
            q.eq(Dish::getStatus, status);
        }
        q.orderByAsc(Dish::getId);
        return PageUtil.vo(dishMapper.selectPage(PageUtil.of(page, size), q));
    }

    public List<Dish> listDishes(String keyword, String category, Integer status) {
        return pageDishes(keyword, category, status, 1, 500).getList();
    }

    @Transactional
    public Dish saveDish(Dish dish) {
        if (dish.getDishName() == null || dish.getDishName().isBlank()
                || dish.getCategory() == null || dish.getCategory().isBlank()) {
            throw new BizException(400, "菜品名称和分类不能为空");
        }
        if (dish.getUnitCost() != null && dish.getUnitCost().compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(400, "单份成本不能为负数");
        }
        Dish dup = dishMapper.selectOne(new LambdaQueryWrapper<Dish>().eq(Dish::getDishName, dish.getDishName()));
        if (dup != null && !dup.getId().equals(dish.getId())) {
            throw new BizException(409, "菜品名称已存在：" + dish.getDishName());
        }
        if (dish.getId() == null) {
            dish.setStatus(dish.getStatus() == null ? 1 : dish.getStatus());
            dishMapper.insert(dish);
            PendingAuditContext.record(dish.getId(), "CreateDish", "EXIST", "CREATED", "", "", "新增菜品：" + dish.getDishName());
        } else {
            Dish old = dishMapper.selectById(dish.getId());
            if (old == null) {
                throw new BizException(404, "菜品不存在");
            }
            dishMapper.updateById(dish);
            PendingAuditContext.record(dish.getId(), "UpdateDish", String.valueOf(old.getStatus()), String.valueOf(dish.getStatus()), "", "", "修改菜品：" + dish.getDishName());
        }
        return dishMapper.selectById(dish.getId());
    }

    @Transactional
    public void deleteDish(Long id) {
        Dish old = dishMapper.selectById(id);
        if (old == null) {
            throw new BizException(404, "菜品不存在");
        }
        dishMapper.deleteById(id);
        nutritionMapper.delete(new LambdaQueryWrapper<Nutrition>().eq(Nutrition::getDishId, id));
        PendingAuditContext.record(id, "DeleteResident", "EXIST", "DELETED", "", "", "删除居民：" + id);
    }

    public List<Nutrition> listNutrition(Long dishId) {
        LambdaQueryWrapper<Nutrition> q = new LambdaQueryWrapper<>();
        if (dishId != null) {
            q.eq(Nutrition::getDishId, dishId);
        }
        return nutritionMapper.selectList(q);
    }

    public Nutrition saveNutrition(Nutrition n) {
        if (n.getDishId() == null) {
            throw new BizException(400, "菜品不能为空");
        }
        if (n.getKcal() == null || n.getKcal().compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(400, "热量不能为空且不能为负数");
        }
        if (dishMapper.selectById(n.getDishId()) == null) {
            throw new BizException(404, "菜品不存在");
        }
        Nutrition old = nutritionMapper.selectOne(
                new LambdaQueryWrapper<Nutrition>().eq(Nutrition::getDishId, n.getDishId()));
        if (old != null) {
            n.setId(old.getId());
            nutritionMapper.updateById(n);
        } else {
            nutritionMapper.insert(n);
        }
        return nutritionMapper.selectOne(new LambdaQueryWrapper<Nutrition>().eq(Nutrition::getDishId, n.getDishId()));
    }

    /** 删除居民（批量导入沿用）时也校验编码重复与手机号重复。 */
    // ---------------- 批量导入与导出 ----------------

    /** 导入居民：读取 Excel 首个工作表，逐行校验；返回成功写入与失败明细。 */
    @Transactional
    public Map<String, Object> importResidents(InputStream in) {
        List<String> errors = new ArrayList<>();
        int ok = 0;
        List<Resident> pending = new ArrayList<>();
        ExcelUtil.read(in, (head, row) -> {
            Map<String, String> m = toNamed(head, row);
            Resident r = new Resident();
            r.setName(m.get("姓名"));
            r.setPhone(m.get("手机号"));
            r.setOrgName(m.getOrDefault("所属社区", ""));
            r.setHealthTagIds(m.getOrDefault("健康标签ID", ""));
            r.setTabooFoods(m.getOrDefault("忌口食物", ""));
            r.setTastePref(m.getOrDefault("口味偏好", ""));
            r.setDailyBudget(parseDecimal(m.get("单餐预算"), new BigDecimal("30.00")));
            r.setSpecialPopulation("1".equals(m.getOrDefault("是否特殊人群", "0").trim()) ? 1 : 0);
            try {
                validateImportResident(r);
                pending.add(r);
            } catch (BizException e) {
                errors.add("手机号 " + r.getPhone() + "：" + e.getMessage());
            }
        });
        Set<String> seenPhones = new HashSet<>();
        for (Resident r : pending) {
            if (!seenPhones.add(r.getPhone())) {
                errors.add("手机号 " + r.getPhone() + "：文件中重复");
                continue;
            }
            Resident dup = residentMapper.selectOne(new LambdaQueryWrapper<Resident>()
                    .eq(Resident::getPhone, r.getPhone()));
            if (dup != null) {
                errors.add("手机号 " + r.getPhone() + "：已存在");
                continue;
            }
            r.setStatus(1);
            residentMapper.insert(r);
            ok++;
        }
        Map<String, Object> result = new HashMap<>();
        result.put("success", ok);
        result.put("failed", errors.size());
        result.put("errors", errors);
        return result;
    }

    private void validateImportResident(Resident r) {
        if (r.getName() == null || r.getName().isBlank()) {
            throw new BizException(400, "姓名不能为空");
        }
        if (r.getPhone() == null || r.getPhone().isBlank()) {
            throw new BizException(400, "手机号不能为空");
        }
        if (!r.getPhone().matches("^1\\d{10}$")) {
            throw new BizException(400, "手机号格式不正确");
        }
        if (r.getDailyBudget() != null && r.getDailyBudget().compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(400, "预算不能为负数");
        }
    }

    /** 导出居民数据为 Excel，表头使用业务列名。 */
    public void exportResidents(OutputStream out) {
        List<String> header = List.of("ID", "姓名", "手机号", "所属社区", "健康标签ID", "忌口食物", "口味偏好", "单餐预算", "是否特殊人群", "状态");
        List<List<Object>> rows = new ArrayList<>();
        for (Resident r : pageResidents(null, null, 1, 500).getList()) {
            rows.add(List.of(
                    String.valueOf(r.getId()),
                    nvl(r.getName()), nvl(r.getPhone()), nvl(r.getOrgName()),
                    nvl(r.getHealthTagIds()), nvl(r.getTabooFoods()), nvl(r.getTastePref()),
                    r.getDailyBudget() == null ? "30" : r.getDailyBudget().toPlainString(),
                    Integer.valueOf(1).equals(r.getSpecialPopulation()) ? "1" : "0",
                    Integer.valueOf(1).equals(r.getStatus()) ? "启用" : "停用"));
        }
        ExcelUtil.write(out, "居民档案", header, rows);
    }

    /** 输出居民导入模板（仅表头）。 */
    public void writeTemplate(OutputStream out) {
        List<String> header = List.of("姓名", "手机号", "所属社区", "健康标签ID", "忌口食物", "口味偏好", "单餐预算", "是否特殊人群");
        ExcelUtil.writeTemplate(out, "居民导入模板", header);
    }

    private Map<String, String> toNamed(Map<Integer, String> head, Map<Integer, String> row) {
        Map<String, String> m = new HashMap<>();
        if (head == null || row == null) {
            return m;
        }
        for (Map.Entry<Integer, String> e : head.entrySet()) {
            String key = e.getValue() == null ? "" : e.getValue().trim();
            String val = row.get(e.getKey());
            if (!key.isEmpty()) {
                m.put(key, val == null ? "" : String.valueOf(val).trim());
            }
        }
        return m;
    }

    private BigDecimal parseDecimal(String s, BigDecimal def) {
        try {
            return s == null || s.isBlank() ? def : new BigDecimal(s.trim());
        } catch (Exception e) {
            throw new BizException(400, "预算格式不正确：" + s);
        }
    }

    private String nvl(String s) {
        return s == null ? "" : s;
    }
}

package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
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

import java.util.List;

@Service
@RequiredArgsConstructor
public class BaseDataService {

    private final ResidentMapper residentMapper;
    private final HealthTagMapper healthTagMapper;
    private final DishMapper dishMapper;
    private final NutritionMapper nutritionMapper;

    public List<Resident> listResidents(String keyword, Integer status) {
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
        return residentMapper.selectList(q);
    }

    public Resident saveResident(Resident r) {
        if (r.getName() == null || r.getPhone() == null) {
            throw new BizException(400, "姓名和手机号不能为空");
        }
        if (r.getId() == null) {
            r.setStatus(r.getStatus() == null ? 1 : r.getStatus());
            residentMapper.insert(r);
        } else {
            residentMapper.updateById(r);
        }
        return r;
    }

    public void deleteResident(Long id) {
        residentMapper.deleteById(id);
    }

    @Transactional
    public void batchResidents(List<Resident> residents) {
        for (Resident r : residents) {
            saveResident(r);
        }
    }

    public List<HealthTag> listTags() {
        return healthTagMapper.selectList(new LambdaQueryWrapper<HealthTag>().orderByAsc(HealthTag::getId));
    }

    public HealthTag saveTag(HealthTag tag) {
        if (tag.getTagCode() == null || tag.getTagName() == null) {
            throw new BizException(400, "标签编码和名称不能为空");
        }
        if (tag.getId() == null) {
            tag.setStatus(tag.getStatus() == null ? 1 : tag.getStatus());
            healthTagMapper.insert(tag);
        } else {
            healthTagMapper.updateById(tag);
        }
        return tag;
    }

    public List<Dish> listDishes(String keyword, String category, Integer status) {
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
        return dishMapper.selectList(q.orderByAsc(Dish::getId));
    }

    @Transactional
    public Dish saveDish(Dish dish) {
        if (dish.getDishName() == null || dish.getCategory() == null) {
            throw new BizException(400, "菜品名称和分类不能为空");
        }
        if (dish.getId() == null) {
            dish.setStatus(dish.getStatus() == null ? 1 : dish.getStatus());
            dishMapper.insert(dish);
        } else {
            dishMapper.updateById(dish);
        }
        return dish;
    }

    public void deleteDish(Long id) {
        dishMapper.deleteById(id);
        nutritionMapper.delete(new LambdaQueryWrapper<Nutrition>().eq(Nutrition::getDishId, id));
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
        Nutrition old = nutritionMapper.selectOne(
                new LambdaQueryWrapper<Nutrition>().eq(Nutrition::getDishId, n.getDishId()));
        if (old != null) {
            n.setId(old.getId());
            nutritionMapper.updateById(n);
        } else {
            nutritionMapper.insert(n);
        }
        return n;
    }
}

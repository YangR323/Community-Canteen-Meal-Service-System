package com.canteen.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.canteen.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    @Select("SELECT meal_type AS mealType, COUNT(*) AS orderCount, "
            + "SUM(quantity) AS totalQuantity, SUM(amount) AS totalAmount "
            + "FROM canteen_order WHERE meal_date = #{mealDate} AND status != 'CANCELED' "
            + "GROUP BY meal_type")
    List<Map<String, Object>> selectMealSummary(LocalDate mealDate);
}

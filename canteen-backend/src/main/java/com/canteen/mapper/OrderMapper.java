package com.canteen.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.canteen.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    @Select("<script>SELECT meal_type AS mealType, COUNT(*) AS orderCount, "
            + "COALESCE(SUM(quantity),0) AS totalQuantity, COALESCE(SUM(amount),0) AS totalAmount "
            + "FROM canteen_order WHERE status != 'CANCELED' "
            + "<if test='mealDate != null'> AND meal_date = #{mealDate} </if>"
            + "GROUP BY meal_type</script>")
    List<Map<String, Object>> selectMealSummary(@Param("mealDate") LocalDate mealDate);

    @Select("<script>SELECT meal_type AS mealType, COUNT(*) AS orderCount, "
            + "COALESCE(SUM(quantity),0) AS totalQuantity, COALESCE(SUM(amount),0) AS totalAmount "
            + "FROM canteen_order WHERE status != 'CANCELED' "
            + "<if test='startDate != null'> AND meal_date &gt;= #{startDate} </if>"
            + "<if test='endDate != null'> AND meal_date &lt;= #{endDate} </if>"
            + "GROUP BY meal_type</script>")
    List<Map<String, Object>> selectMealSummaryRange(@Param("startDate") LocalDate startDate,
                                                     @Param("endDate") LocalDate endDate);
}

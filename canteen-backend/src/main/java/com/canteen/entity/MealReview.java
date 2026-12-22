package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 订单满意度评价：原始评分和文字只增不改；差评处理状态单独推进。 */
@Data
@TableName("meal_review")
public class MealReview {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orderId;
    private Long residentId;
    private Long userId;
    private Integer overallScore;
    private Integer tasteScore;
    private Integer portionScore;
    private Integer freshnessScore;
    private Integer serviceScore;
    private String tagCodes;
    private String feedback;
    private Integer anonymous;
    private Integer negative;
    private String handlingStatus;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}

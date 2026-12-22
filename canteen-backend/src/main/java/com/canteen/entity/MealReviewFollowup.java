package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 差评回访/售后跟进记录：追加保存，不覆盖已有处理历史。 */
@Data
@TableName("meal_review_followup")
public class MealReviewFollowup {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long reviewId;
    private String handlingStatus;
    private String followUpType;
    private String note;
    private Long handlerId;
    private String handlerName;
    private LocalDateTime createdAt;
}

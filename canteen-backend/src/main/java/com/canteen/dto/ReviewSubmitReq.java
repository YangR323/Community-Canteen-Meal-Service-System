package com.canteen.dto;

import lombok.Data;

import java.util.List;

@Data
public class ReviewSubmitReq {
    private Long orderId;
    private Integer overallScore;
    private Integer tasteScore;
    private Integer portionScore;
    private Integer freshnessScore;
    private Integer serviceScore;
    private List<String> tags;
    private String comment;
    private Boolean anonymous;
}

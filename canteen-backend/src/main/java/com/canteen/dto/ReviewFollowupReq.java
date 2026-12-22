package com.canteen.dto;

import lombok.Data;

@Data
public class ReviewFollowupReq {
    private String handlingStatus;
    private String followUpType;
    private String note;
}

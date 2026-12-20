package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("audit_log")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String operator;
    private String role;
    private String module;
    private String action;
    private String bizId;
    private String beforeStatus;
    private String afterStatus;
    private String opinion;
    private String requestIp;
    private Integer success;
    private String errorMsg;
    private String remark;
    private Integer retryCount;
    private LocalDateTime lastRetryTime;
    private String retryStatus;
    private LocalDateTime createTime;
}

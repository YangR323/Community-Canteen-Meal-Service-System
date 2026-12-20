package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/** 高权限账号注册申请：管理员审核通过后才创建 canteen_user 记录。 */
@Data
@TableName("account_apply")
public class AccountApply {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    @JsonIgnore
    private String password;
    private String realName;
    private String role;
    private String phone;
    private String reason;
    private String status;
    private String opinion;
    private String auditBy;
    private LocalDateTime createTime;
    private LocalDateTime auditTime;
}

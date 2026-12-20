package com.canteen.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("canteen_user")
public class CanteenUser {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    private String password;
    private String role;
    private String roleName;
    private String realName;
    /** 居民账号绑定的居民档案 ID，非居民账号为空。 */
    private Long residentId;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

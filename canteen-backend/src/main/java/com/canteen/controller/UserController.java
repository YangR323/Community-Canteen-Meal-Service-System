package com.canteen.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.common.R;
import com.canteen.entity.CanteenUser;
import com.canteen.mapper.CanteenUserMapper;
import com.canteen.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 账号管理接口（仅管理员），提供账号列表、启用停用与密码重置。
 */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final CanteenUserMapper userMapper;

    @GetMapping
    public R<List<Map<String, Object>>> list() {
        List<Map<String, Object>> rows = userMapper.selectList(
                        new LambdaQueryWrapper<CanteenUser>().orderByAsc(CanteenUser::getId))
                .stream()
                .map(u -> Map.<String, Object>of(
                        "id", u.getId(), "username", u.getUsername(), "role", u.getRole(),
                        "roleName", u.getRoleName(), "realName", u.getRealName() == null ? "" : u.getRealName(),
                        "status", u.getStatus()))
                .toList();
        return R.ok(rows);
    }

    @PostMapping("/{id}/status")
    public R<Void> changeStatus(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        CanteenUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "账号不存在");
        }
        Integer status = body.get("status") == null ? null : ((Number) body.get("status")).intValue();
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(400, "状态只能是 0 或 1");
        }
        if ("admin".equals(user.getUsername()) && status == 0) {
            throw new BizException(400, "管理员账号不能停用");
        }
        user.setStatus(status);
        userMapper.updateById(user);
        return R.ok();
    }

    @PostMapping("/{id}/password")
    public R<Void> resetPassword(@PathVariable Long id, @RequestBody Map<String, String> body) {
        CanteenUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "账号不存在");
        }
        String pwd = body.get("password");
        if (pwd == null || pwd.length() < 6) {
            throw new BizException(400, "密码长度不能少于6位");
        }
        user.setPassword(AuthService.passwordHash(pwd));
        userMapper.updateById(user);
        return R.ok();
    }
}

package com.canteen.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.common.R;
import com.canteen.entity.CanteenUser;
import com.canteen.mapper.CanteenUserMapper;
import com.canteen.entity.AccountApply;
import com.canteen.service.AuthService;
import com.canteen.service.UserAccountService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 账号管理接口（仅管理员）：账号列表、启用停用、密码重置、后台创建账号、高权限注册申请审核。
 */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final CanteenUserMapper userMapper;
    private final UserAccountService userAccountService;

    @GetMapping
    public R<List<Map<String, Object>>> list() {
        List<Map<String, Object>> rows = userMapper.selectList(
                        new LambdaQueryWrapper<CanteenUser>().orderByAsc(CanteenUser::getId))
                .stream()
                .map(u -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", u.getId());
                    row.put("username", u.getUsername());
                    row.put("role", u.getRole());
                    row.put("roleName", u.getRoleName());
                    row.put("realName", u.getRealName() == null ? "" : u.getRealName());
                    row.put("residentId", u.getResidentId());
                    row.put("status", u.getStatus());
                    return row;
                })
                .toList();
        return R.ok(rows);
    }

    /** 管理员后台直接创建账号（任意角色，绕开注册申请）。 */
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        CanteenUser user = userAccountService.createByAdmin(body);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", user.getId());
        row.put("username", user.getUsername());
        row.put("role", user.getRole());
        row.put("roleName", user.getRoleName());
        row.put("realName", user.getRealName());
        row.put("residentId", user.getResidentId());
        row.put("status", user.getStatus());
        return R.ok(row);
    }

    @GetMapping("/applies")
    public R<List<AccountApply>> applies(@RequestParam(required = false) String status) {
        return R.ok(userAccountService.listApplies(status));
    }

    @PostMapping("/applies/{id}/approve")
    public R<Map<String, Object>> approve(@PathVariable Long id,
                                          @RequestBody(required = false) Map<String, String> body,
                                          HttpServletRequest request) {
        String opinion = body == null ? null : body.get("opinion");
        CanteenUser user = userAccountService.approve(id, opinion, currentUser(request));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", user.getId());
        row.put("username", user.getUsername());
        row.put("role", user.getRole());
        row.put("roleName", user.getRoleName());
        return R.ok(row);
    }

    @PostMapping("/applies/{id}/reject")
    public R<Void> reject(@PathVariable Long id,
                          @RequestBody(required = false) Map<String, String> body,
                          HttpServletRequest request) {
        userAccountService.reject(id, body == null ? null : body.get("opinion"), currentUser(request));
        return R.ok();
    }

    private String currentUser(HttpServletRequest request) {
        Object u = request.getAttribute("currentUser");
        return u == null ? "system" : String.valueOf(u);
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

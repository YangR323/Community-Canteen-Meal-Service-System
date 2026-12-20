package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.entity.AccountApply;
import com.canteen.entity.CanteenUser;
import com.canteen.entity.Resident;
import com.canteen.mapper.AccountApplyMapper;
import com.canteen.mapper.CanteenUserMapper;
import com.canteen.mapper.ResidentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 账号获取流程：
 * - 居民可自助注册，直接得到 RESIDENT 账号并创建本人居民档案；
 * - 营养师/厨师/管理员不能自助获得：公开注册只产生待审核申请，须管理员审核通过，或由管理员后台直接创建。
 */
@Service
@RequiredArgsConstructor
public class UserAccountService {

    public static final Set<String> ROLES = Set.of("ADMIN", "NUTRITIONIST", "KITCHEN", "RESIDENT");
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{4,20}$");
    private static final Pattern PHONE = Pattern.compile("^1\\d{10}$");

    private final CanteenUserMapper userMapper;
    private final ResidentMapper residentMapper;
    private final AccountApplyMapper applyMapper;

    @Transactional
    public Map<String, Object> register(Map<String, String> body) {
        String username = trim(body.get("username"));
        String password = body.get("password");
        String realName = trim(body.get("realName"));
        String requestedRole = trim(body.get("role"));
        String role = (requestedRole.isEmpty() ? "RESIDENT" : requestedRole).toUpperCase();
        String phone = trim(body.get("phone"));
        String orgName = trim(body.get("orgName"));
        String reason = trim(body.get("reason"));
        if (!ROLES.contains(role)) {
            throw new BizException(400, "角色不合法");
        }
        validateAccount(username, password, realName);
        if (findByUsername(username) != null) {
            throw new BizException(409, "用户名已存在，请更换");
        }
        if ("RESIDENT".equals(role)) {
            if (!PHONE.matcher(phone).matches()) {
                throw new BizException(400, "居民注册须填写正确的11位手机号");
            }
            if (residentMapper.selectCount(new LambdaQueryWrapper<Resident>().eq(Resident::getPhone, phone)) > 0) {
                throw new BizException(409, "该手机号已登记居民档案，请直接登录或联系管理员");
            }
            Resident resident = new Resident();
            resident.setName(realName);
            resident.setPhone(phone);
            resident.setOrgName(orgName.isEmpty() ? "未填写" : orgName);
            resident.setHealthTagIds("");
            resident.setTabooFoods("");
            resident.setTastePref("");
            resident.setDailyBudget(new BigDecimal("30.00"));
            resident.setSpecialPopulation(0);
            resident.setStatus(1);
            resident.setVersion(0);
            residentMapper.insert(resident);

            CanteenUser user = buildUser(username, password, "RESIDENT", realName, resident.getId());
            userMapper.insert(user);
            return Map.of("type", "USER", "message", "注册成功，请使用新账号登录");
        }
        Long pending = applyMapper.selectCount(new LambdaQueryWrapper<AccountApply>()
                .eq(AccountApply::getUsername, username)
                .eq(AccountApply::getStatus, "PENDING"));
        if (pending != null && pending > 0) {
            throw new BizException(409, "该用户名已有待审核申请，请等待管理员处理");
        }
        AccountApply apply = new AccountApply();
        apply.setUsername(username);
        apply.setPassword(AuthService.passwordHash(password));
        apply.setRealName(realName);
        apply.setRole(role);
        apply.setPhone(phone);
        apply.setReason(reason);
        apply.setStatus("PENDING");
        apply.setOpinion("");
        apply.setAuditBy("");
        apply.setCreateTime(LocalDateTime.now());
        applyMapper.insert(apply);
        return Map.of("type", "APPLY", "applyId", apply.getId(),
                "message", "申请已提交：" + AuthService.roleName(role) + "账号须经管理员审核通过后才能登录");
    }

    public List<AccountApply> listApplies(String status) {
        LambdaQueryWrapper<AccountApply> q = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq(AccountApply::getStatus, status);
        }
        q.orderByDesc(AccountApply::getId);
        return applyMapper.selectList(q);
    }

    @Transactional
    public CanteenUser approve(Long applyId, String opinion, String operator) {
        AccountApply apply = requirePendingApply(applyId);
        if (findByUsername(apply.getUsername()) != null) {
            throw new BizException(409, "用户名已被注册占用，无法通过该申请");
        }
        CanteenUser user = new CanteenUser();
        user.setUsername(apply.getUsername());
        user.setPassword(apply.getPassword());
        user.setRole(apply.getRole());
        user.setRoleName(AuthService.roleName(apply.getRole()));
        user.setRealName(apply.getRealName());
        user.setStatus(1);
        userMapper.insert(user);

        apply.setStatus("APPROVED");
        apply.setOpinion(trim(opinion));
        apply.setAuditBy(operator == null ? "" : operator);
        apply.setAuditTime(LocalDateTime.now());
        applyMapper.updateById(apply);
        return user;
    }

    @Transactional
    public void reject(Long applyId, String opinion, String operator) {
        AccountApply apply = requirePendingApply(applyId);
        String note = trim(opinion);
        if (note.isEmpty()) {
            throw new BizException(400, "拒绝申请须填写审核意见");
        }
        apply.setStatus("REJECTED");
        apply.setOpinion(note);
        apply.setAuditBy(operator == null ? "" : operator);
        apply.setAuditTime(LocalDateTime.now());
        applyMapper.updateById(apply);
    }

    /** 管理员后台直接创建账号，可创建任意角色。 */
    @Transactional
    public CanteenUser createByAdmin(Map<String, Object> body) {
        String username = trim(str(body.get("username")));
        String password = str(body.get("password"));
        String realName = trim(str(body.get("realName")));
        String role = trim(str(body.get("role"))).toUpperCase();
        if (!ROLES.contains(role)) {
            throw new BizException(400, "角色不合法");
        }
        validateAccount(username, password, realName);
        if (findByUsername(username) != null) {
            throw new BizException(409, "用户名已存在");
        }
        Long residentId = null;
        if ("RESIDENT".equals(role)) {
            Object rid = body.get("residentId");
            if (rid == null || String.valueOf(rid).isBlank()) {
                throw new BizException(400, "居民账号须关联居民档案");
            }
            residentId = ((Number) rid).longValue();
            if (residentMapper.selectById(residentId) == null) {
                throw new BizException(404, "关联的居民档案不存在");
            }
            Long bound = userMapper.selectCount(new LambdaQueryWrapper<CanteenUser>()
                    .eq(CanteenUser::getResidentId, residentId));
            if (bound != null && bound > 0) {
                throw new BizException(409, "该居民档案已绑定其他账号");
            }
        }
        CanteenUser user = buildUser(username, password, role, realName, residentId);
        userMapper.insert(user);
        return user;
    }

    private AccountApply requirePendingApply(Long applyId) {
        AccountApply apply = applyMapper.selectById(applyId);
        if (apply == null) {
            throw new BizException(404, "注册申请不存在");
        }
        if (!"PENDING".equals(apply.getStatus())) {
            throw new BizException(400, "该申请已处理，不能重复审核");
        }
        return apply;
    }

    private CanteenUser buildUser(String username, String password, String role, String realName, Long residentId) {
        CanteenUser user = new CanteenUser();
        user.setUsername(username);
        user.setPassword(AuthService.passwordHash(password));
        user.setRole(role);
        user.setRoleName(AuthService.roleName(role));
        user.setRealName(realName);
        user.setResidentId(residentId);
        user.setStatus(1);
        return user;
    }

    private CanteenUser findByUsername(String username) {
        return userMapper.selectOne(new LambdaQueryWrapper<CanteenUser>().eq(CanteenUser::getUsername, username));
    }

    private void validateAccount(String username, String password, String realName) {
        if (!USERNAME.matcher(username).matches()) {
            throw new BizException(400, "用户名须为4-20位字母、数字或下划线");
        }
        if (password == null || password.length() < 6 || password.length() > 32) {
            throw new BizException(400, "密码长度须为6-32位");
        }
        if (realName.isEmpty() || realName.length() > 20) {
            throw new BizException(400, "姓名必填且不超过20个字");
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}

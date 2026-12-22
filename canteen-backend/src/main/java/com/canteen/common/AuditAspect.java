package com.canteen.common;

import com.canteen.entity.AuditLog;
import com.canteen.mapper.AuditLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 审计切面：拦截关键业务服务方法。
 * - @Before：对登录、创建订单、重试等直接登记一条成功日志（兼容旧行为）；
 * - @AfterReturning：将业务方法通过 PendingAuditContext 登记的状态前→后、意见等快照写库；
 * - @AfterThrowing：写失败日志（含成功登记的若干快照，含执行到一半失败时的状态），供失败任务重试。
 * 重试时业务方法名/模块名统一，RetryAuditService 依据 module + action 分派。
 */
@Aspect
@Component
@RequiredArgsConstructor
@Slf4j
public class AuditAspect {

    private static final String KEY_POINTCUT = "execution(* com.canteen.service.OrderService.*(..))"
            + " || execution(* com.canteen.service.RetryAuditService.retry*(..))"
            + " || execution(* com.canteen.service.DietPlanService.*(..))"
            + " || execution(* com.canteen.service.BaseDataService.*(..))"
            + " || execution(* com.canteen.service.ReviewService.submit(..))"
            + " || execution(* com.canteen.service.ReviewService.followup(..))"
            + " || execution(* com.canteen.service.AuthService.login(..))";

    private volatile boolean auditing = false;

    private final AuditLogMapper auditLogMapper;

    @Before("execution(* com.canteen.service.RetryAuditService.retry*(..))"
            + " || execution(* com.canteen.service.OrderService.create(..))"
            + " || execution(* com.canteen.service.AuthService.login(..))")
    public void before(JoinPoint jp) {
        if (auditing) {
            return;
        }
        auditing = true;
        try {
            save(jp, true, null);
        } finally {
            auditing = false;
        }
    }

    @AfterReturning(pointcut = KEY_POINTCUT, returning = "ret")
    public void afterReturning(JoinPoint jp, Object ret) {
        if (auditing) {
            return;
        }
        auditing = true;
        try {
            for (PendingAuditContext.Snapshot s : PendingAuditContext.drain()) {
                AuditLog row = base(jp);
                row.setAction(firstNonBlank(s.action(), jp.getSignature().getName()));
                row.setBizId(firstNonBlank(s.bizId(), row.getBizId()));
                row.setRemark(s.detail());
                row.setBeforeStatus(s.before() == null ? "" : s.before());
                row.setAfterStatus(s.after() == null ? "" : s.after());
                row.setOpinion(s.opinion() == null ? "" : s.opinion());
                if (!s.operator().isBlank() && (row.getOperator() == null || "system".equals(row.getOperator()))) {
                    row.setOperator(s.operator());
                }
                row.setSuccess(1);
                row.setErrorMsg("");
                auditLogMapper.insert(row);
            }
        } catch (Exception ex) {
            log.warn("审计日志写入失败: {}", ex.getMessage());
        } finally {
            auditing = false;
        }
    }

    @AfterThrowing(pointcut = "execution(* com.canteen.service..*(..))", throwing = "e")
    public void afterThrowing(JoinPoint jp, Throwable e) {
        if (auditing) {
            return;
        }
        auditing = true;
        try {
            java.util.List<PendingAuditContext.Snapshot> snaps = PendingAuditContext.drain();
            String msg = e.getMessage() == null ? "" : truncate(e.getMessage(), 250);
            boolean written = false;
            for (PendingAuditContext.Snapshot s : snaps) {
                AuditLog row = base(jp);
                row.setAction(firstNonBlank(s.action(), jp.getSignature().getName()));
                row.setBizId(firstNonBlank(s.bizId(), row.getBizId()));
                row.setRemark(s.detail());
                row.setBeforeStatus(s.before() == null ? "" : s.before());
                row.setAfterStatus(s.after() == null ? "" : s.after());
                row.setOpinion(s.opinion() == null ? "" : s.opinion());
                if (!s.operator().isBlank() && (row.getOperator() == null || "system".equals(row.getOperator()))) {
                    row.setOperator(s.operator());
                }
                row.setSuccess(0);
                row.setErrorMsg(msg);
                auditLogMapper.insert(row);
                written = true;
            }
            if (!written) {
                AuditLog failed = base(jp);
                failed.setSuccess(0);
                failed.setErrorMsg(msg);
                auditLogMapper.insert(failed);
            }
        } catch (Exception ex) {
            log.warn("审计日志写入失败: {}", ex.getMessage());
        } finally {
            auditing = false;
        }
    }

    private void save(JoinPoint jp, boolean success, String error) {
        try {
            AuditLog row = base(jp);
            row.setSuccess(success ? 1 : 0);
            row.setErrorMsg(error == null ? "" : truncate(error, 250));
            auditLogMapper.insert(row);
        } catch (Exception ex) {
            log.warn("审计日志写入失败: {}", ex.getMessage());
        }
    }

    private AuditLog base(JoinPoint jp) {
        HttpServletRequest req = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            req = attrs.getRequest();
        }
        AuditLog row = new AuditLog();
        String u = req == null || req.getAttribute("currentUser") == null ? null : String.valueOf(req.getAttribute("currentUser"));
        String rl = req == null || req.getAttribute("currentRole") == null ? null : String.valueOf(req.getAttribute("currentRole"));
        row.setOperator(u != null && !"null".equals(u) && !u.isBlank() ? u : "system");
        row.setRole(rl != null && !"null".equals(rl) ? rl : "");
        row.setModule(jp.getTarget().getClass().getSimpleName());
        row.setAction(jp.getSignature().getName());
        row.setBizId(bizId(jp.getArgs()));
        row.setRequestIp(req == null ? "" : req.getRemoteAddr());
        row.setBeforeStatus("");
        row.setAfterStatus("");
        row.setOpinion("");
        row.setRemark("");
        row.setSuccess(1);
        row.setErrorMsg("");
        return row;
    }

    private String bizId(Object[] args) {
        if (args == null) {
            return "";
        }
        for (Object a : args) {
            if (a instanceof Long l) {
                return String.valueOf(l);
            }
        }
        String s = String.valueOf(args[0]);
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    private String firstNonBlank(String a, String b) {
        return a == null || a.isBlank() ? (b == null ? "" : b) : a;
    }

    private String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}

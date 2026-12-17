package com.canteen.common;

import com.canteen.entity.AuditLog;
import com.canteen.mapper.AuditLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Component
@RequiredArgsConstructor
@Slf4j
public class AuditAspect {

    private final AuditLogMapper auditLogMapper;

    @Before("execution(* com.canteen.service.*(..)) && (execution(* com.canteen.service.OrderService.*(..)) || execution(* com.canteen.service.DietPlanService.*(..)) || execution(* com.canteen.service.BaseDataService.delete*(..)) || execution(* com.canteen.service.BaseDataService.update*(..)))")
    public void before(JoinPoint jp) {
        write(jp, true, null);
    }

    @AfterThrowing(pointcut = "execution(* com.canteen.service.*(..))", throwing = "e")
    public void afterThrowing(JoinPoint jp, Throwable e) {
        write(jp, false, e.getMessage());
    }

    private void write(JoinPoint jp, boolean success, String error) {
        try {
            HttpServletRequest req = null;
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                req = attrs.getRequest();
            }
            AuditLog logRow = new AuditLog();
            logRow.setOperator(req == null ? "system" : String.valueOf(req.getAttribute("currentUser")));
            logRow.setRole(req == null ? "" : String.valueOf(req.getAttribute("currentRole")));
            logRow.setModule(jp.getTarget().getClass().getSimpleName());
            logRow.setAction(jp.getSignature().getName());
            logRow.setBizId(length(jp.getArgs()));
            logRow.setRequestIp(req == null ? "" : req.getRemoteAddr());
            logRow.setSuccess(success ? 1 : 0);
            logRow.setErrorMsg(error == null ? "" : error);
            auditLogMapper.insert(logRow);
        } catch (Exception ex) {
            log.warn("审计日志写入失败: {}", ex.getMessage());
        }
    }

    private String length(Object[] args) {
        if (args == null || args.length == 0) {
            return "";
        }
        String s = String.valueOf(args[0]);
        return s.length() > 60 ? s.substring(0, 60) : s;
    }
}

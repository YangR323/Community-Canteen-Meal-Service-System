package com.canteen.common;

import com.canteen.entity.AuditLog;
import com.canteen.mapper.AuditLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Deque;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * 规则校验服务：记录被拦截的违规操作，供失败任务重试与审计追踪。
 * 使用 @Component 延迟到运行时注入 Mapper，避免与校验器形成循环依赖。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RuleViolationRecorder {

    private static final int MAX_PER_REQUEST = 20;

    private final AuditLogMapper auditLogMapper;
    private final ThreadLocal<Deque<AuditLog>> pending = ThreadLocal
            .withInitial(ConcurrentLinkedDeque::new);

    public void record(String module, String action, String bizId, String error, String opinion) {
        if (pending.get().size() >= MAX_PER_REQUEST) {
            return;
        }
        AuditLog logRow = new AuditLog();
        HttpServletRequest req = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            req = attrs.getRequest();
        }
        logRow.setOperator(req == null ? "system" : String.valueOf(req.getAttribute("currentUser")));
        logRow.setRole(req == null ? "" : String.valueOf(req.getAttribute("currentRole")));
        logRow.setModule(module);
        logRow.setAction(action);
        logRow.setBizId(bizId == null ? "" : bizId);
        logRow.setRequestIp(req == null ? "" : req.getRemoteAddr());
        logRow.setSuccess(0);
        logRow.setErrorMsg(error == null ? "" : (error.length() > 250 ? error.substring(0, 250) : error));
        logRow.setOpinion(opinion == null ? "" : opinion);
        pending.get().add(logRow);
    }

    /** 将本次请求的违规记录刷入数据库（由切面在请求结束时调用）。 */
    public void flush() {
        Deque<AuditLog> queue = pending.get();
        pending.remove();
        while (!queue.isEmpty()) {
            try {
                auditLogMapper.insert(queue.poll());
            } catch (Exception e) {
                log.warn("违规操作审计写入失败: {}", e.getMessage());
            }
        }
    }

    public void clear() {
        pending.remove();
    }
}

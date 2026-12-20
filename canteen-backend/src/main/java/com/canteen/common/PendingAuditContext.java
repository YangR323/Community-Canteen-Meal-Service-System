package com.canteen.common;

import java.util.ArrayList;
import java.util.List;

/**
 * 请求级审计上下文：业务方法登记「动作、状态前→后、意见、业务描述」，切面统一落库。
 */
public final class PendingAuditContext {

    public record Snapshot(String action, String bizId, String before, String after,
                           String opinion, String operator, String detail) {
    }

    private static final ThreadLocal<List<Snapshot>> HOLDER = ThreadLocal.withInitial(ArrayList::new);

    private PendingAuditContext() {
    }

    /** 登记一条审计快照：bizId 业务主键，action 业务动作名，before/after 状态前→后，opinion 意见，operator 操作人（空则用当前登录用户），detail 业务描述。 */
    public static void record(Long bizId, String action, String before, String after, String opinion,
                              String operator, String detail) {
        record(action, bizId == null ? "" : String.valueOf(bizId), before, after, opinion, operator, detail);
    }

    public static void record(String action, String bizId, String before, String after, String opinion,
                              String operator, String detail) {
        HOLDER.get().add(new Snapshot(nvl(action), nvl(bizId), nvl(before), nvl(after), nvl(opinion), nvl(operator), nvl(detail)));
    }

    /** 兼容旧四参签名：record(before, after, opinion, bizId)。 */
    public static void record(String before, String after, String opinion, String bizId) {
        record("变更", bizId, before, after, opinion, "", "");
    }

    public static List<Snapshot> drain() {
        List<Snapshot> list = HOLDER.get();
        HOLDER.remove();
        return list;
    }

    public static void clear() {
        HOLDER.remove();
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}

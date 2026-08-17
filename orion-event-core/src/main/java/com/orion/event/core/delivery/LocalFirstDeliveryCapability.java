package com.orion.event.core.delivery;

/**
 * LOCAL_FIRST 投递所需安全拓扑的不可变判定结果。
 *
 * @param enabled        是否允许规划和发布 LOCAL_FIRST
 * @param consumerId     启用时使用的精确 receipt identity
 * @param disabledReason 禁用时的确定性原因
 */
public record LocalFirstDeliveryCapability(
        boolean enabled,
        String consumerId,
        String disabledReason) {

    public static final String CANONICAL_BEAN_NAME = "localFirstDeliveryCapability";

    public LocalFirstDeliveryCapability {
        if (enabled) {
            if (consumerId == null || consumerId.isBlank() || "__default__".equals(consumerId)) {
                throw new IllegalArgumentException(
                        "enabled LOCAL_FIRST capability requires an exact consumerId");
            }
            if (disabledReason != null) {
                throw new IllegalArgumentException(
                        "enabled LOCAL_FIRST capability must not have a disabledReason");
            }
        } else {
            if (consumerId != null) {
                throw new IllegalArgumentException(
                        "disabled LOCAL_FIRST capability must not have a consumerId");
            }
            if (disabledReason == null || disabledReason.isBlank()) {
                throw new IllegalArgumentException(
                        "disabled LOCAL_FIRST capability requires a disabledReason");
            }
        }
    }

    public static LocalFirstDeliveryCapability enabled(String consumerId) {
        return new LocalFirstDeliveryCapability(true, consumerId, null);
    }

    public static LocalFirstDeliveryCapability disabled(String reason) {
        return new LocalFirstDeliveryCapability(false, null, reason);
    }

    public String requireConsumerId() {
        if (!enabled) {
            throw new IllegalStateException(
                    "LOCAL_FIRST delivery capability is disabled: " + disabledReason);
        }
        return consumerId;
    }
}

package com.orion.core.constans;

import com.google.common.base.CaseFormat;

public interface Constant {
    String INTEGRATION_EVENT = "INTEGRATION_EVENT";
    String EVENT_TOPIC_SUFFIX = CaseFormat.LOWER_UNDERSCORE + "EVENT";

    /**
     * 默认
     */
    int DEFAULT = 0;
}

package com.orion.core.uid;

import com.orion.core.domain.EntityId;
import lombok.experimental.UtilityClass;

@UtilityClass
public class IdGenerateService {
    public Long safeLong(EntityId id) {
        if (id == null)
            return null;
        try {
            return safeLong(id.getValue());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public Long safeLong(String idVal) {
        if (idVal == null || idVal.isBlank())
            return null;
        try {
            return Long.valueOf(idVal);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

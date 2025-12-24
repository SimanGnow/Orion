package com.orion.core.constans;

import java.util.Objects;

public interface BaseEnum {
    Integer getCode();
    
    static <T extends Enum<T> & BaseEnum> T fromCode(Class<T> enumClass, Integer code) {
        if (code == null) return null;
        
        for (T enumConstant : enumClass.getEnumConstants()) {
            if (Objects.equals(enumConstant.getCode(), code)) {
                return enumConstant;
            }
        }
        throw new IllegalArgumentException("Invalid code: " + code + " for enum: " + enumClass.getSimpleName());
    }
}
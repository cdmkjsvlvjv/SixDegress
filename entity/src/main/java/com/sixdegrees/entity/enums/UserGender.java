package com.sixdegrees.entity.enums;

import com.baomidou.mybatisplus.annotation.EnumValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum UserGender {

    MALE(0, "男性"),
    FEMALE(1, "女性"),
    OTHER(2, "神秘性别");

    @EnumValue
    private final int code;

    private final String description;

    public static UserGender fromCode(Integer code) {
        if (code == null) {
            throw new IllegalArgumentException("userGender 不能为空");
        }
        for (UserGender gender : values()) {
            if (gender.code == code) {
                return gender;
            }
        }
        throw new IllegalArgumentException("未知的用户性别：" + code);
    }
}

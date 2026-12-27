package com.sixdegrees.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.sixdegrees.entity.enums.UserGender;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@NoArgsConstructor
@TableName("tb_user_info")
public class UserInfo {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 用户主键ID，关联 tb_user_login.id
     */
    private Long userId;

    /**
     * 用户名
     */
    private String userName;

    /**
     * 用户性别：0-男性，1-女性，2-神秘性别
     */
    private UserGender userGender;

    /**
     * 用户签名
     */
    private String userSignature;

    /**
     * 用户头像链接
     */
    private String userProfile;

    /**
     * 用户资产
     */
    private BigDecimal money;

    private Instant createTime;
    private Instant updateTime;

    public UserInfo newUserInfo(Long userId) {
        UserInfo userInfo = new UserInfo();
        userInfo.userId = userId;
        userInfo.userName = userId.toString();
        userInfo.userGender = UserGender.OTHER;
        userInfo.userSignature = "伟大无需多言";
        userInfo.userProfile = "";
        userInfo.money = BigDecimal.ZERO;
        return userInfo;
    }
}

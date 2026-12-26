package com.sixdegrees.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@NoArgsConstructor
@TableName("tb_user_login")
public class UserLogin {

    public static final int DELETED = 0;
    public static final int ACTIVE = 1;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String userId;

    /**
     * BCrypt hash, never the raw password.
     */
    private String password;

    /**
     * 0 = deleted, 1 = not deleted.
     */
    private Integer deleted;

    private Instant createTime;
    private Instant updateTime;

    public UserLogin(String userId, String password) {
        Instant now = Instant.now();
        this.userId = userId;
        this.password = password;
        this.deleted = ACTIVE;
        this.createTime = now;
        this.updateTime = now;
    }
}

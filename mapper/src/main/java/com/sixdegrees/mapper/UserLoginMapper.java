package com.sixdegrees.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sixdegrees.entity.UserLogin;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserLoginMapper extends BaseMapper<UserLogin> {
}

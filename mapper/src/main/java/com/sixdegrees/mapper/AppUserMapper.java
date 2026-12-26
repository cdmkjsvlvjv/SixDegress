package com.sixdegrees.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sixdegrees.repository.entity.AppUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AppUserMapper extends BaseMapper<AppUser> {
}

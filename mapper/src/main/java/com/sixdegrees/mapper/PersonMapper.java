package com.sixdegrees.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sixdegrees.repository.entity.Person;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PersonMapper extends BaseMapper<Person> {
}

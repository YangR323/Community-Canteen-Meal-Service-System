package com.canteen.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.canteen.entity.CanteenUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface CanteenUserMapper extends BaseMapper<CanteenUser> {
}

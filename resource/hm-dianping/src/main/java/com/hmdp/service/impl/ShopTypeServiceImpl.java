package com.hmdp.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopTypeService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType> implements IShopTypeService {

//    @Autowired
//    private StringRedisTemplate stringRedisTemplate;
//
//    @Override
//    public Result queryTypeList() {
//        List<String> shopTypeJson = stringRedisTemplate.opsForList().range(RedisConstants.CACHE_SHOP_TYPE_KEY, 0, -1);
//        if(CollectionUtil.isNotEmpty(shopTypeJson)){
//            List<ShopType> shopTypeList = new ArrayList<>();
//            for (String shopType : shopTypeJson) {
//                shopTypeList.add(JSONUtil.toBean(shopType, ShopType.class));
//            }
////            Collections.sort(shopTypeList,(o1, o2) -> o1.getSort()-o2.getSort());
//            return Result.ok(shopTypeList);
//        }
//
//        List<ShopType> shopTypeList = query().orderByAsc("sort").list();
//
//        if (shopTypeList == null || shopTypeList.size() == 0){
//            return Result.fail("店铺类型不存在");
//        }
//        for (ShopType shopType : shopTypeList) {
//            shopTypeJson.add(JSONUtil.toJsonStr(shopType));
//        }
//        stringRedisTemplate.opsForList().rightPushAll(RedisConstants.CACHE_SHOP_TYPE_KEY,shopTypeJson);
//        return Result.ok(shopTypeList);
//    }
    //String类型实现缓存
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Override
    public Result queryTypeList() {
        //在redis中查询缓存
        String shopTypeJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_TYPE_KEY);
        //如果redis中存在，直接返回
        if (StrUtil.isNotBlank(shopTypeJson)){
            //将Json转为List类型输出
            List<ShopType> shopTypeList = JSONUtil.toList(shopTypeJson, ShopType.class);
            return Result.ok(shopTypeList);
        }
        //如果redis中不存在，按照顺序查询数据库
        List<ShopType> shopTypeList = query().orderByAsc("sort").list();
        //判断在数据库中不存在，返回错误
        if (shopTypeList == null || shopTypeList.size() == 0){
            return Result.fail("店铺类型不存在");
        }
        //如果数据库中存在，将数据写入redis中
        stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_TYPE_KEY,JSONUtil.toJsonStr(shopTypeList));

        return Result.ok(shopTypeList);
    }
}

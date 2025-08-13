package com.hmdp.service.impl;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RedisData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private CacheClient cacheClient;

    @Override
    public Result queryById(Long id) {
        //缓存穿透：使用缓存""值解决
        //Shop shop = queryWithPassThrough(id);
        //调用封装方法
        /*Shop shop = cacheClient.queryWithPassThrough(RedisConstants.CACHE_SHOP_KEY, id, Shop.class,
                this::getById, RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);*/

        //缓存击穿：使用互斥锁解决
        //Shop shop = queryWithMutex(id);
        Shop shop = cacheClient.queryWithMutex(RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY, id, Shop.class,
                this::getById, RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);

        //缓存击穿：使用逻辑过期解决
        //使用该方法时，需要对店铺进行预热
        //Shop shop = queryWithLogicalExpire(id);
//        Shop shop = cacheClient.queryWithLogicalExpire(RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
//                id, Shop.class, this::getById,
//                RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);

        if (shop == null){
            return Result.fail("店铺不存在");
        }

        return Result.ok(shop);
    }

        /*//缓存穿透方法：""值缓存
    public Shop queryWithPassThrough(Long id) {
        //1.从redis中查询商铺缓存
        String shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
        //①如果redis中存在真实的商铺数据，直接返回
        if (StrUtil.isNotBlank(shopJson)){
            Shop shop = JSONUtil.toBean(shopJson, Shop.class);
            return shop;
        }
        //②如果redis中不为null值（可能为""," ","\t","\n","\t\n"）
        if (shopJson != null){
            return null;
        }
        //③redis中不存在(为null值)，根据id查询数据库
        Shop shop = getById(id);
        //2.数据库中不存在，返回错误
        if (shop == null){
            //将空值("")写入redis中
            stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY + id, "",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
            return null;
        }
        //3.数据库中存在，写入redis中
        stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY + id, JSONUtil.toJsonStr(shop),RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        //4.返回数据
        return shop;
    }
*/

/*    //缓存击穿：使用互斥锁解决
    public Shop queryWithMutex(Long id) {
        //1.从redis中查询商铺缓存
        String shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
        //①如果redis中存在真实的商铺数据，直接返回
        if (StrUtil.isNotBlank(shopJson)){
            Shop shop = JSONUtil.toBean(shopJson, Shop.class);
            return shop;
        }
        //②如果redis中不为null值（可能为""," ","\t","\n","\t\n"）
        if (shopJson != null){
            return null;
        }
        //③redis中不存在(为null值)
        //1.获取互斥锁
        Shop shop = null;
        try {
            boolean isLock = tryLock(RedisConstants.LOCK_SHOP_KEY + id);
            //2.判断是否获取锁成功
            //3.获取锁失败，则休眠并重试
            if (!isLock){
                Thread.sleep(50);
                return queryWithMutex(id);
            }
            //4.获取锁成功，根据id查询数据库，写入redis中
            //再次检测redis中是否存在缓存数据
            //从redis中查询商铺缓存
            shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
            //①如果redis中存在真实的商铺数据，直接返回
            if (StrUtil.isNotBlank(shopJson)){
                shop = JSONUtil.toBean(shopJson, Shop.class);
                return shop;
            }
            //②如果redis中不为null值（可能为""," ","\t","\n","\t\n"）
            if (shopJson != null){
                return null;
            }
            //redis中不存在，根据id查询数据库
            shop = getById(id);
            //模拟缓存重建的延时
            Thread.sleep(200);
            //数据库中不存在，返回错误
            if (shop == null){
                //将空值("")写入redis中
                stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY + id, "",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
                return null;
            }
            //数据库中存在，写入redis中
            stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY + id, JSONUtil.toJsonStr(shop),RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            //5.释放锁
            unlock(RedisConstants.LOCK_SHOP_KEY + id);
        }

        //6.返回数据
        return shop;
    }*/

    /*
    //定义线程池
    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);

    //缓存击穿: 使用逻辑过期方式解决
    //这里是对热点数据进行处理，前提是得先对热点数据进行预热，否则一直无法命中
    public Shop queryWithLogicalExpire(Long id) {
        //1.从redis中查询商铺缓存
        String shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
        //2.如果在redis中未命中，返回错误
        if (StrUtil.isBlank(shopJson)){
            return null;
        }
        //3.如果命中，获取redis中的数据，进行逻辑过期时间判断
        //需要先把json反序列化为对象
        RedisData redisData = JSONUtil.toBean(shopJson, RedisData.class);
        //两种方式转为Shop类型
        Shop shop = JSONUtil.toBean((JSONObject) redisData.getData(),Shop.class);
//        Shop shop = JSONUtil.toBean(redisData.getData().toString(), Shop.class);
        LocalDateTime expireTime = redisData.getExpireTime();
        //未过期，直接返回店铺信息
        if (expireTime.isAfter(LocalDateTime.now())){
            return shop;
        }
        //已过期，尝试获取锁
        String lockKey = RedisConstants.LOCK_SHOP_KEY + id;
        boolean isLock = tryLock(lockKey);
        //获取锁成功
        if(isLock){
            //再次检测redis缓存数据的逻辑过期时间是否过期（双重检测）
            shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
            if (StrUtil.isBlank(shopJson)){
                return null;
            }
            redisData = JSONUtil.toBean(shopJson, RedisData.class);
            shop = JSONUtil.toBean((JSONObject) redisData.getData(),Shop.class);
            expireTime = redisData.getExpireTime();
            if (expireTime.isAfter(LocalDateTime.now())){
                return shop;
            }

            //获取锁成功，开启独立线程，实现缓存重建
            CACHE_REBUILD_EXECUTOR.submit(() -> {
                //获取锁成功，开启独立线程，实现缓存重建（调用编写的缓存重建方法）
                try {
                    saveShop2Redis(id, 30L);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    unlock(lockKey);
                }
            });
        }
        //获取锁失败，返回过期数据
        return shop;
    }*/

/*    //使用setnx来实现互斥锁
    private boolean tryLock(String key){
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", 10, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }

    //释放锁
    private void unlock(String key){
        stringRedisTemplate.delete(key);
    }

    //逻辑过期：缓存重建方法
    public void saveShop2Redis(Long id, Long expireMinutes) throws InterruptedException {
        //1.查询店铺数据
        Shop shop = getById(id);
        //模拟缓存重建的延时为200毫秒
        Thread.sleep(200);
        //2.封装逻辑过期时间
        RedisData redisData = new RedisData();
        redisData.setData(shop);
        redisData.setExpireTime(LocalDateTime.now().plusMinutes(expireMinutes));
        //3.写入redis
        stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY + id, JSONUtil.toJsonStr(redisData));
    }*/

    @Override
    @Transactional
    public Result update(Shop shop) {
        Long id = shop.getId();
        if (id == null){
            return Result.fail("店铺id不能为空");
        }
        //1.更新数据库
        updateById(shop);
        //2.删除缓存
        stringRedisTemplate.delete(RedisConstants.CACHE_SHOP_KEY + shop.getId());
        return Result.ok();
    }
}

package com.hmdp.utils;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.hmdp.entity.Shop;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

@Component
public class CacheClient {

    private final StringRedisTemplate stringRedisTemplate;

    public CacheClient(StringRedisTemplate redisTemplate, StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }


    //写入普通类型到redis中
    public void set(String key, Object value, Long time, TimeUnit unit) {
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), time, unit);
    }


    //写入逻辑过期类型到redis中
    public void setWithLogicalExpire(String key, Object value, Long time, TimeUnit unit) {
        // 设置逻辑过期
        RedisData redisData = new RedisData();
        redisData.setData(value);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(time)));
        // 写入redis
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData), time, unit);
    }

    // 缓存穿透：使用缓存""值解决
    public <R,ID> R queryWithPassThrough(String keyPrefix, ID id, Class<R> type,
                                         Function<ID,R> queryFromDb,
                                         Long time, TimeUnit unit) {
        //1.从redis中查询商铺缓存
        String key = keyPrefix + id;
        String json = stringRedisTemplate.opsForValue().get(key);
        //①如果redis中存在真实的商铺数据，直接返回
        if (StrUtil.isNotBlank(json)) {
            // 存在，直接返回
            return JSONUtil.toBean(json, type);
        }
        //②如果redis中不为null值（可能为""," ","\t","\n","\t\n"）
        if (json != null){
            return null;
        }
        //2.redis中不存在(即为null值)，根据id查询数据库
        R r = queryFromDb.apply(id);
        //3.数据库中不存在，返回错误
        if (r == null) {
            //将空值("")写入redis中
            stringRedisTemplate.opsForValue().set(key, "",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
            return null;
        }
        //4.数据库中存在，写入redis中
        this.set(key, r, time, unit);
        return r;
    }

    //缓存击穿: 使用互斥锁解决
    public <R,ID> R queryWithMutex(String keyPrefix, String lockKeyPrefix, ID id, Class<R> type, Function<ID,R> queryFromDb, Long time, TimeUnit unit){
        //1.从redis中查询商铺缓存
        String key = keyPrefix + id;
        String lockKey = lockKeyPrefix + id;
        String json = stringRedisTemplate.opsForValue().get(key);
        //①如果redis中存在真实的商铺数据，直接返回
        if (StrUtil.isNotBlank(json)){
            return JSONUtil.toBean(json, type);
        }
        //②如果redis中不为null值（可能为""," ","\t","\n","\t\n"）
        if (json != null){
            return null;
        }
        //③redis中不存在(即为null值)
        R r = null;
        try {
            boolean isLock = tryLock(lockKey);
            //2.判断是否获取锁成功
            //3.获取锁失败，则休眠并重试
            if (!isLock){
                Thread.sleep(50);
                return queryWithMutex(keyPrefix, lockKeyPrefix, id, type, queryFromDb, time, unit);
            }
            //4.获取锁成功，根据id查询数据库，写入redis中
            //再次检测redis中是否存在缓存数据
            //从redis中查询商铺缓存
            json = stringRedisTemplate.opsForValue().get( key);
            //①如果redis中存在真实的商铺数据，直接返回
            if (StrUtil.isNotBlank(json)){
                r = JSONUtil.toBean(json, type);
                return r;
            }
            //②如果redis中不为null值（可能为""," ","\t","\n","\t\n"）
            if (json != null){
                return null;
            }
            //redis中不存在，根据id查询数据库
            r = queryFromDb.apply(id);
            //模拟缓存重建的延时
            Thread.sleep(200);
            //数据库中不存在，返回错误
            if (r == null){
                //将空值("")写入redis中
                stringRedisTemplate.opsForValue().set(key, "",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
                return null;
            }
            //数据库中存在，写入redis中
            this.set(key, r, time, unit);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            //5.释放锁
            unlock(lockKey);
        }
        //6.返回数据
        return r;
    }


    //缓存击穿: 使用逻辑过期方式解决
    //这里是对热点数据进行处理，前提是得先对热点数据进行预热，否则一直无法命中
    //定义线程池
    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);
    public <R,ID> R queryWithLogicalExpire(String keyPrefix, String lockKeyPrefix, ID id, Class<R> type, Function<ID,R> queryFromDb, Long time, TimeUnit unit){
        //1.从redis中查询商铺缓存
        String key = keyPrefix + id;
        String json = stringRedisTemplate.opsForValue().get(key);

        //2.如果在redis中未命中，返回错误
        if (StrUtil.isBlank(json)){
            return null;
        }
        //3.如果命中，获取redis中的数据，进行逻辑过期时间判断
        //需要先把json反序列化为对象
        RedisData redisData = JSONUtil.toBean(json, RedisData.class);
        //类型转换
        R r = JSONUtil.toBean((JSONObject) redisData.getData(), type);
        LocalDateTime expireTime = redisData.getExpireTime();
        //未过期，直接返回店铺信息
        if (expireTime.isAfter(LocalDateTime.now())){
            return r;
        }
        //已过期，尝试获取锁
        boolean isLock = tryLock(lockKeyPrefix + id);
        //获取锁成功
        if(isLock){
            //再次检测redis缓存数据的逻辑过期时间是否过期（双重检测）
            json = stringRedisTemplate.opsForValue().get(keyPrefix + id);
            if (StrUtil.isBlank(json)){
                return null;
            }
            redisData = JSONUtil.toBean(json, RedisData.class);
            r = JSONUtil.toBean((JSONObject) redisData.getData(), type);
            expireTime = redisData.getExpireTime();
            if (expireTime.isAfter(LocalDateTime.now())){
                return r;
            }
            //二次判断逻辑过期时间已过期
            //获取锁成功，开启独立线程，实现缓存重建
            CACHE_REBUILD_EXECUTOR.submit(() -> {
                try {
                    R r1 = queryFromDb.apply(id);
                    this.setWithLogicalExpire(key, r1, time, unit);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    unlock(key);
                }
            });
        }
        //获取锁失败，返回过期数据
        return r;
    }
    // 使用setnx来实现互斥锁
    private boolean tryLock(String key){
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", 10, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }

    // 释放锁
    private void unlock(String key){
        stringRedisTemplate.delete(key);
    }
}

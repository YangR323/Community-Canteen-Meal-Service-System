package com.canteen.lock;

import com.canteen.common.BizException;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Service
public class MealLockService {

    private final RedissonClient redissonClient;

    public MealLockService(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    public <T> T lockMeal(String key, Supplier<T> action) {
        RLock lock = redissonClient.getLock("canteen:meal:" + key);
        try {
            if (!lock.tryLock(2, 10, TimeUnit.SECONDS)) {
                throw new BizException(409, "当前餐次下单繁忙，请稍后重试");
            }
            return action.get();
        } catch (BizException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(503, "下单等待被中断");
        } catch (Exception e) {
            throw new BizException(500, "下单失败：" + e.getMessage());
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    public boolean isLocked(String key) {
        return redissonClient.getLock("canteen:meal:" + key).isLocked();
    }
}

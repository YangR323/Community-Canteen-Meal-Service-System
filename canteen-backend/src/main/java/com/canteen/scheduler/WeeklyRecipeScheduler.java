package com.canteen.scheduler;

import com.canteen.dto.DietSolveReq;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Recipe;
import com.canteen.mapper.HealthTagMapper;
import com.canteen.service.DietPlanService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Slf4j
@Component
@RequiredArgsConstructor
public class WeeklyRecipeScheduler {

    private final HealthTagMapper healthTagMapper;
    private final DietPlanService dietPlanService;

    @Scheduled(cron = "0 0 2 * * MON")
    public void generateWeeklyRecipe() {
        for (HealthTag tag : healthTagMapper.selectList(null)) {
            try {
                DietSolveReq req = new DietSolveReq();
                req.setHealthTagId(tag.getId());
                Recipe recipe = dietPlanService.generate(
                        tag.getId(), LocalDate.now().plusDays(1), "LUNCH",
                        dietPlanService.solve(req));
                log.info("周食谱已生成待确认: {}", recipe.getId());
            } catch (Exception e) {
                log.warn("标签 {} 周食谱生成失败: {}", tag.getTagName(), e.getMessage());
            }
        }
    }
}

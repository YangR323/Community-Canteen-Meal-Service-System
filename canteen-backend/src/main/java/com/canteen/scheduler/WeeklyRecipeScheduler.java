package com.canteen.scheduler;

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
        LocalDate monday = LocalDate.now().with(java.time.temporal.WeekFields.ISO.dayOfWeek(), 1);
        try {
            dietPlanService.generateWeeklyRecipes(monday);
            log.info("周食谱定时生成完成 monday={}", monday);
        } catch (Exception e) {
            log.warn("周食谱生成失败: {}", e.getMessage());
        }
    }
}

<template>
  <div class="stats-page">
    <section class="card filter-card no-print">
      <div class="filter-head">
        <div>
          <h3>统计看板</h3>
          <p>从订餐规模、营收毛利、人群结构、菜品营养到基础数据，一页看清食堂运营情况。</p>
        </div>
        <span v-if="dash" class="updated">数据更新于 {{ dash.generatedAt }}</span>
      </div>
      <div class="quick-row">
        <span class="quick-label">快捷时段</span>
        <button v-for="q in quickRanges" :key="q.key" type="button" class="plain quick-btn"
                :class="{ active: activeQuick === q.key }" @click="applyQuick(q.key)">{{ q.label }}</button>
      </div>
      <div class="filters">
        <label class="field"><span>开始日期</span><input v-model="startDate" type="date" aria-label="开始日期" /></label>
        <label class="field"><span>结束日期</span><input v-model="endDate" type="date" aria-label="结束日期" /></label>
        <label class="field"><span>餐次</span>
          <select v-model="mealType" aria-label="餐次">
            <option value="">全部餐次</option>
            <option value="BREAKFAST">早餐</option>
            <option value="LUNCH">午餐</option>
            <option value="DINNER">晚餐</option>
          </select>
        </label>
        <label class="field"><span>社区</span>
          <select v-model="orgName" aria-label="社区">
            <option value="">全部社区</option>
            <option v-for="item in communities" :key="item" :value="item">{{ item }}</option>
          </select>
        </label>
        <label class="field"><span>食谱适用人群</span>
          <select v-model="healthTagId" aria-label="食谱适用人群">
            <option value="">全部人群</option>
            <option v-for="tag in tagOptions" :key="tag.id" :value="String(tag.id)">
              {{ tag.tagName }}{{ tag.status === 1 ? '' : '（已停用）' }}
            </option>
          </select>
        </label>
        <div class="filter-actions">
          <button type="button" class="primary-btn" :disabled="loading" @click="search">{{ loading ? '查询中…' : '查询统计' }}</button>
          <button v-if="canExport" type="button" class="plain" :disabled="exporting || !dash" @click="exportXlsx">{{ exporting ? '导出中…' : '导出 Excel' }}</button>
          <button type="button" class="plain" @click="printPage">打印</button>
        </div>
      </div>
      <p v-if="activeFilterText" class="applied-note">当前展示：{{ activeFilterText }}</p>
    </section>

    <p v-if="error" class="error alert-box">{{ error }}</p>
    <div v-if="loading && !dash" class="card loading-box">正在汇总统计看板…</div>

    <template v-if="dash">
      <div class="print-summary">统计看板　{{ activeFilterText }}</div>

      <section class="kpi-grid" aria-label="核心指标">
        <article v-for="k in kpis" :key="k.label" class="card kpi-card" :class="k.tone">
          <div class="kpi-label">{{ k.label }}</div>
          <div class="kpi-value">{{ k.value }}<small>{{ k.unit }}</small></div>
          <div class="kpi-hint">{{ k.hint }}</div>
        </article>
      </section>

      <section class="trend-row">
        <article class="card chart-card">
          <div class="section-head">
            <div>
              <h4>每日订餐趋势</h4>
              <p>按订餐日期统计有效订单，已取消订单不计入。</p>
            </div>
            <div class="legend">
              <span><i class="dot blue"></i>有效订单（单）</span>
              <span><i class="dot teal"></i>有效餐份（份）</span>
            </div>
          </div>
          <div v-if="overview.validOrderCount > 0" class="chart-wrap">
            <svg :viewBox="`0 0 ${trendChart.width} ${trendChart.height}`" role="img"
                 :aria-label="`${dash.startDate} 至 ${dash.endDate} 每日订餐趋势`">
              <defs>
                <linearGradient id="qtyFill" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stop-color="#2f9e8f" stop-opacity="0.28" />
                  <stop offset="100%" stop-color="#2f9e8f" stop-opacity="0.02" />
                </linearGradient>
              </defs>
              <g>
                <line v-for="g in trendChart.grid" :key="`g-${g.label}-${g.y}`" :x1="trendChart.left"
                      :x2="trendChart.width - trendChart.right" :y1="g.y" :y2="g.y" class="grid-line" />
                <text v-for="g in trendChart.grid" :key="`gl-${g.label}-${g.y}`" :x="trendChart.left - 9"
                      :y="g.y + 4" text-anchor="end" class="axis-text">{{ g.label }}</text>
                <text v-for="t in trendChart.xTicks" :key="`x-${t.x}-${t.label}`" :x="t.x"
                      :y="trendChart.height - 10" text-anchor="middle" class="axis-text">{{ t.label }}</text>
              </g>
              <path :d="trendChart.area" fill="url(#qtyFill)" />
              <polyline :points="trendChart.qtyPoints" fill="none" stroke="#2f9e8f" stroke-width="2.4"
                        stroke-linejoin="round" stroke-linecap="round" />
              <polyline :points="trendChart.orderPoints" fill="none" stroke="#1f4e79" stroke-width="2.6"
                        stroke-linejoin="round" stroke-linecap="round" />
              <template v-if="trendChart.showDots">
                <circle v-for="(p, i) in trendChart.dots" :key="`d-${i}`" :cx="p.x" :cy="p.qy" r="3.2"
                        fill="#fff" stroke="#2f9e8f" stroke-width="1.8">
                  <title>{{ p.title }}</title>
                </circle>
                <circle v-for="(p, i) in trendChart.dots" :key="`o-${i}`" :cx="p.x" :cy="p.oy" r="3.2"
                        fill="#fff" stroke="#1f4e79" stroke-width="1.8">
                  <title>{{ p.title }}</title>
                </circle>
              </template>
            </svg>
          </div>
          <div v-else class="empty-box">所选范围内暂无有效订单，趋势图暂时没有数据。</div>
          <details class="daily-detail">
            <summary>查看每日明细（{{ dailyTrend.length }} 天）</summary>
            <div class="scroll-box">
              <table class="data-table compact">
                <thead><tr><th>日期</th><th>有效订单（单）</th><th>有效餐份（份）</th><th>销售额（元）</th></tr></thead>
                <tbody>
                  <tr v-for="d in dailyTrend" :key="d.date" :class="{ muted: !d.orderCount }">
                    <td>{{ d.date }}</td><td>{{ fmtInt(d.orderCount) }}</td>
                    <td>{{ fmtInt(d.totalQuantity) }}</td><td>{{ fmtMoney(d.revenue) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </details>
        </article>

        <div class="side-stack">
          <article class="card">
            <div class="section-head"><div><h4>餐次结构</h4><p>各餐次有效订单与餐份占比</p></div></div>
            <div class="meal-list">
              <div v-for="m in mealDistribution" :key="m.mealType" class="meal-row">
                <div class="meal-main">
                  <span class="meal-name"><i class="dot" :class="`meal-dot-${m.mealType}`"></i>{{ m.label }}</span>
                  <span class="meal-numbers"><strong>{{ fmtInt(m.totalQuantity) }}</strong> 份 · {{ fmtInt(m.orderCount) }} 单</span>
                </div>
                <div class="bar-track"><div class="bar-fill" :class="`meal-fill-${m.mealType}`"
                                             :style="{ width: pctWidth(m.share) }"></div></div>
                <div class="meal-foot"><span>占有效餐份 {{ fmtPct(m.share) }}</span><span>销售额 {{ fmtMoney(m.revenue) }}</span></div>
              </div>
            </div>
          </article>

          <article class="card">
            <div class="section-head"><div><h4>订单状态分布</h4><p>包含已取消订单，共 {{ fmtInt(statusTotal) }} 单</p></div></div>
            <template v-if="statusTotal > 0">
              <div class="stacked-bar status-bar">
                <span v-for="s in statusDistribution.filter(x => x.count > 0)" :key="s.status"
                      :style="{ width: pctWidth(s.share), background: statusColor(s.status) }" :title="`${s.label} ${s.count} 单`"></span>
              </div>
              <div class="status-list">
                <div v-for="s in statusDistribution" :key="s.status" class="status-row">
                  <span class="status-name"><i class="dot" :style="{ background: statusColor(s.status) }"></i>{{ s.label }}</span>
                  <span class="status-count"><strong>{{ fmtInt(s.count) }}</strong> 单</span>
                  <span class="status-share">{{ fmtPct(s.share) }}</span>
                </div>
              </div>
            </template>
            <div v-else class="empty-box small">所选范围暂无订单记录。</div>
          </article>
        </div>
      </section>

      <section class="two-col">
        <article class="card">
          <div class="section-head">
            <div><h4>社区订餐统计</h4><p>订单指标仅统计有效订单；“档案居民”为当前启用的居民档案数。</p></div>
          </div>
          <div class="scroll-box">
            <table class="data-table community-table">
              <thead>
                <tr><th>社区</th><th>订餐居民 / 档案</th><th>有效订单</th><th>有效份数</th><th>销售额（元）</th><th>特殊餐</th></tr>
              </thead>
              <tbody>
                <tr v-for="c in communityStats" :key="c.orgName" :class="{ muted: !c.orderCount }">
                  <td><strong>{{ c.orgName }}</strong></td>
                  <td>{{ fmtInt(c.orderedResidentCount) }} / {{ fmtInt(c.residentCount) }}</td>
                  <td>{{ fmtInt(c.orderCount) }}</td>
                  <td>{{ fmtInt(c.totalQuantity) }}</td>
                  <td>{{ fmtMoney(c.revenue) }}</td>
                  <td>{{ fmtInt(c.specialQuantity) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-if="!communityStats.length" class="empty-box small">暂无社区数据。</p>
        </article>

        <article class="card">
          <div class="section-head">
            <div><h4>食谱适用人群</h4><p>按食谱目标健康标签统计，同一订单只归入一个人群。</p></div>
          </div>
          <div v-if="healthTagStats.length" class="tag-list">
            <div v-for="(t, idx) in healthTagStats" :key="t.tagId ?? 'none'" class="tag-row">
              <div class="tag-head">
                <span class="tag-name"><span class="rank-dot">{{ idx + 1 }}</span>{{ t.tagName }}</span>
                <span><strong>{{ fmtInt(t.totalQuantity) }}</strong> 份 · {{ fmtInt(t.orderCount) }} 单</span>
              </div>
              <div class="bar-track"><div class="bar-fill teal-fill" :style="{ width: pctWidth(t.share) }"></div></div>
              <div class="meal-foot"><span>占有效餐份 {{ fmtPct(t.share) }}</span><span>销售额 {{ fmtMoney(t.revenue) }}</span></div>
            </div>
          </div>
          <div v-else class="empty-box small">所选范围暂无带适用人群的有效订单。</div>
        </article>
      </section>

      <section class="card dish-section">
        <div class="section-head">
          <div><h4>菜品与营养分析</h4><p>菜品份次 = 有效订单份数 × 食谱中的菜品数（按历史食谱拆分统计）。</p></div>
        </div>
        <div class="dish-grid">
          <div>
            <h5>热销菜品 TOP {{ topDishes.length || 10 }}</h5>
            <div v-if="topDishes.length" class="scroll-box">
              <table class="data-table dish-table">
                <thead><tr><th>排名</th><th>菜品</th><th>分类</th><th>出现订单</th><th>菜品份次</th></tr></thead>
                <tbody>
                  <tr v-for="(d, i) in topDishes" :key="d.dishId">
                    <td><span class="rank-badge" :class="{ top3: i < 3 }">{{ i + 1 }}</span></td>
                    <td><strong>{{ d.dishName }}</strong></td>
                    <td><span class="category-pill">{{ d.category }}</span></td>
                    <td>{{ fmtInt(d.orderCount) }} 单</td>
                    <td>
                      <div class="mini-bar-row">
                        <span>{{ fmtInt(d.servings) }} 份次</span>
                        <div class="mini-track"><span :style="{ width: pctWidth(d.servings / maxDishServings) }"></span></div>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div v-else class="empty-box small">暂无有效订单的菜品拆分数据。</div>
          </div>

          <div class="category-panel">
            <h5>菜品分类占比</h5>
            <div v-if="dishCategories.length" class="category-list">
              <div v-for="(c, idx) in dishCategories" :key="c.category" class="category-row">
                <div class="category-head"><span>{{ c.category }}</span><strong>{{ fmtInt(c.servings) }} 份次 · {{ fmtPct(c.share) }}</strong></div>
                <div class="bar-track"><div class="bar-fill" :style="{ width: pctWidth(c.share), background: palette[idx % palette.length] }"></div></div>
              </div>
            </div>
            <div v-else class="empty-box small">暂无菜品分类数据。</div>
          </div>
        </div>

        <div class="nutrition-block">
          <div class="nutrition-head">
            <div><h5>每份营养均值</h5><p>仅按“整份食谱所有菜品均有营养记录”的有效订单加权平均，避免漏项拉低均值。</p></div>
            <span class="coverage-text" v-if="nutrition.totalServings > 0">覆盖 {{ fmtInt(nutrition.coveredServings) }} / {{ fmtInt(nutrition.totalServings) }} 份</span>
          </div>
          <div v-if="nutrition.coveredServings > 0" class="nutrition-grid">
            <div v-for="n in nutrientItems" :key="n.label" class="nutrient-card">
              <span class="nutrient-label">{{ n.label }}</span>
              <span class="nutrient-value">{{ n.value }}<small>{{ n.unit }}</small></span>
            </div>
          </div>
          <div v-else class="empty-box small">暂无营养记录齐全的食谱，无法计算每份营养均值。</div>
        </div>
      </section>

      <section class="card satisfaction-card">
        <div class="section-head satisfaction-head">
          <div>
            <h4>居民满意度</h4>
            <p>统计当前筛选范围内有效订单的居民评价，已取消订单不计入；分项均分只计算实际填写该项的评价。</p>
          </div>
          <button type="button" class="plain satisfaction-link" @click="goReviews()">进入满意度管理</button>
        </div>
        <div v-if="!satisfaction.reviewCount" class="empty-box small">
          所选范围内暂无居民评价。订单送达后居民可在“订餐厨房”评价，管理员可在“评价管理”查看与跟进差评。
        </div>
        <template v-else>
          <div class="sat-overview">
            <div class="sat-score-block">
              <span class="sat-kicker">平均总体满意度</span>
              <div class="sat-main"><strong>{{ fmtScore(satisfaction.averageScore) }}</strong><span>/ 5 分</span></div>
              <RatingStars :model-value="Number(satisfaction.averageScore || 0)" readonly precision size="lg" />
              <p class="sat-meta">已评价 {{ fmtInt(satisfaction.reviewCount) }} 条 · 参评率 {{ fmtPct(satisfaction.participationRate) }}</p>
              <p v-if="latestReviewAt" class="sat-latest">最近评价：{{ latestReviewAt }}</p>
            </div>
            <div class="sat-dimension-grid">
              <div v-for="d in satisfactionDimensions" :key="d.key" class="sat-dimension">
                <div class="sat-dimension-head"><span>{{ d.label }}</span><strong>{{ d.count ? fmtScore(d.averageScore) : '—' }}</strong></div>
                <div class="sat-bar"><span :style="{ width: satBarWidth(d.averageScore) }"></span></div>
                <small>{{ d.count ? `${fmtInt(d.count)} 条有效评分` : '暂未评分' }}</small>
              </div>
            </div>
            <div class="sat-quality">
              <div class="sat-quality-title">评价结构与处理进度</div>
              <div class="sat-quality-row good"><span>好评（4–5 星）</span><strong>{{ fmtPct(satisfaction.positiveRate) }}</strong><small>{{ fmtInt(satisfaction.positiveCount) }} 条</small></div>
              <div class="sat-quality-row neutral"><span>一般（3 星）</span><strong>{{ fmtInt(satisfaction.neutralCount) }}</strong><small>不计入差评</small></div>
              <div class="sat-quality-row bad"><span>差评（1–2 星）</span><strong>{{ fmtPct(satisfaction.negativeRate) }}</strong><small>{{ fmtInt(satisfaction.negativeCount) }} 条</small></div>
              <div class="sat-quality-row pending"><span>待处理差评</span><strong>{{ fmtInt(satisfaction.negativePendingCount) }}</strong><small>待管理员跟进</small></div>
              <div class="sat-quality-row resolved"><span>已处理 / 无需处理</span><strong>{{ fmtInt(Math.max(0, Number(satisfaction.negativeCount || 0) - Number(satisfaction.negativeOpenCount || 0))) }}</strong><small>差评已闭环</small></div>
            </div>
          </div>

          <div v-if="negativeReviews.length" class="sat-negative-block">
            <div class="sat-negative-head">
              <div><h5>低分评价跟进</h5><p>优先展示待处理、跟进中的差评；当前范围内共有 {{ fmtInt(satisfaction.negativeCount) }} 条差评。</p></div>
              <button type="button" class="plain small-link" @click="goReviews()">全部评价</button>
            </div>
            <div class="neg-list">
              <div v-for="r in negativeReviews" :key="r.id" class="neg-item">
                <div class="neg-top">
                  <div class="neg-info">
                    <RatingStars :model-value="r.overallScore" readonly size="sm" />
                    <strong>{{ r.overallScore }} 星</strong>
                    <span class="sat-status" :class="satStatusClass(r.handlingStatus)">{{ r.handlingStatusLabel }}</span>
                    <span v-if="r.anonymous" class="sat-anon">匿名评价</span>
                    <time>{{ r.createdAt }}</time>
                  </div>
                  <button type="button" class="plain small-link" @click="goReviews(r.id)">{{ r.handlingStatus === 'PENDING' ? '去跟进' : '查看详情' }}</button>
                </div>
                <p class="neg-comment">{{ r.comment || '居民未填写文字反馈' }}</p>
                <div v-if="r.tags && r.tags.length" class="neg-tags">
                  <span v-for="t in r.tags" :key="t.code" :class="{ negative: t.sentiment === 'NEGATIVE' }">{{ t.label }}</span>
                </div>
              </div>
            </div>
          </div>
        </template>
      </section>

      <section class="card base-card">
        <div class="section-head">
          <div><h4>基础数据概览</h4><p>当前基础档案快照，不受上方订单日期、社区、人群筛选影响。</p></div>
        </div>
        <div class="base-grid">
          <div class="base-tile"><span>居民档案</span><strong>{{ fmtInt(base.residentActive) }}<small> 人启用</small></strong>
            <p>共 {{ fmtInt(base.residentTotal) }} 人 · 特殊人群 {{ fmtInt(base.specialResidentCount) }} 人 · 覆盖 {{ fmtInt(base.communityCount) }} 个社区</p></div>
          <div class="base-tile"><span>健康标签</span><strong>{{ fmtInt(base.tagActive) }}<small> 个启用</small></strong>
            <p>共 {{ fmtInt(base.tagTotal) }} 个健康标签</p></div>
          <div class="base-tile"><span>菜品档案</span><strong>{{ fmtInt(base.dishActive) }}<small> 个启用</small></strong>
            <p>共 {{ fmtInt(base.dishTotal) }} 个菜品 · {{ fmtInt(base.categoryCount) }} 个分类</p></div>
          <div class="base-tile"><span>周食谱</span><strong>{{ fmtInt(base.recipeTotal) }}<small> 个食谱</small></strong>
            <p>其中已发布 {{ fmtInt(base.publishedRecipeCount) }} 个</p></div>
        </div>
        <div class="base-progress-row">
          <div class="progress-item">
            <div class="progress-head"><span>菜品营养档案完整率</span><strong>{{ fmtPct(base.nutritionCoverageRate) }}</strong></div>
            <div class="bar-track"><div class="bar-fill teal-fill" :style="{ width: pctWidth(base.nutritionCoverageRate) }"></div></div>
            <p>已录入营养的启用菜品 {{ fmtInt(base.nutritionDishCount) }} / {{ fmtInt(base.dishActive) }} 个</p>
          </div>
          <div class="progress-item">
            <div class="progress-head"><span>食谱状态分布</span><strong>{{ fmtInt(base.recipeTotal) }} 个</strong></div>
            <div class="stacked-bar recipe-bar">
              <span v-for="s in base.recipeStatuses.filter(x => x.count > 0)" :key="s.status"
                    :style="{ width: pctWidth(s.share), background: recipeColor(s.status) }" :title="`${s.label} ${s.count} 个`"></span>
            </div>
            <div class="recipe-legend">
              <span v-for="s in base.recipeStatuses" :key="s.status"><i class="dot" :style="{ background: recipeColor(s.status) }"></i>{{ s.label }} {{ s.count }}</span>
            </div>
          </div>
        </div>
      </section>

      <section class="card simulation-card">
        <div class="section-head sim-head">
          <div>
            <h4>备餐能力评估</h4>
            <p>独立工具：根据所选时间范围、餐次和计划订餐量，对比菜品备餐能力。</p>
          </div>
          <button v-if="canSimulate" type="button" class="plain no-print" :disabled="loadingSim" @click="simulate">
            {{ loadingSim ? '计算中…' : '开始评估' }}
          </button>
        </div>
        <div v-if="canSimulate" class="sim-controls no-print">
          <label class="field"><span>计划订餐量（份）</span>
            <input v-model="plannedQuantity" type="number" min="0" placeholder="可选，如 1000" />
          </label>
          <span class="sim-hint">留空时按实际订单份数评估；填写后按该计划量测算备餐能力。</span>
        </div>
        <p v-if="simError" class="error alert-box">{{ simError }}</p>
        <template v-if="sim">
          <div class="sim-result-head">
            <span>{{ sim.startDate }} 至 {{ sim.endDate }}（{{ sim.days }} 天）· {{ mealLabel(sim.mealType) }}</span>
            <strong :class="sim.feasible ? 'sim-ok' : 'sim-bad'">{{ sim.feasible ? '备餐能力满足需求' : '备餐能力不足' }}</strong>
          </div>
          <div class="sim-metrics">
            <div><span>订单数</span><strong>{{ fmtInt(sim.orderCount) }}</strong></div>
            <div><span>总份数</span><strong>{{ fmtInt(sim.totalQuantity) }}</strong></div>
            <div><span>计划订餐量</span><strong>{{ fmtInt(sim.plannedQuantity) }}</strong></div>
            <div><span>备餐能力</span><strong>{{ fmtInt(sim.capacity) }}</strong></div>
            <div><span>剩余能力</span><strong>{{ fmtInt(sim.remainingCapacity) }}</strong></div>
            <div><span>利用率</span><strong>{{ fmtPct(sim.utilization) }}</strong></div>
          </div>
          <p v-for="w in sim.warnings || []" :key="w" class="sim-warning">{{ w }}</p>
          <div v-if="sim.dishes && sim.dishes.length" class="scroll-box">
            <table class="data-table compact">
              <thead><tr><th>菜品ID</th><th>菜品</th><th>预估份数</th><th>预警</th></tr></thead>
              <tbody><tr v-for="d in sim.dishes" :key="d.dishId">
                <td>{{ d.dishId }}</td><td>{{ d.dishName }}</td><td>{{ d.estimatedLoad ?? d.estimatedPortions }}</td>
                <td><span :class="d.overflow ? 'sim-bad' : 'sim-ok'">{{ d.overflow ? '超过产能' : d.warning || '正常' }}</span></td>
              </tr></tbody>
            </table>
          </div>
        </template>
        <p v-else-if="canSimulate && !loadingSim" class="empty-box small">点击“开始评估”查看份数、备餐能力、利用率与菜品负载预警。</p>
      </section>

      <!-- [AI-FEATURE-BEGIN] 独立只读的AI需求预测，不随历史统计筛选变化，不自动写业务数据。 -->
      <AiForecastPanel v-if="aiEnabled" />
      <!-- [AI-FEATURE-END] -->

      <footer class="stats-note">
        <p>统计口径：有效订单 = 排除已取消的全部订单；订单完成率 = 已完成订单 ÷ 有效订单；取消率 = 已取消订单 ÷ 全部订单。</p>
        <p>金额口径：销售额取订单售价；估算食材成本按当前食谱成本 × 订单份数估算；毛利 = 销售额 − 估算食材成本。特殊人群餐按居民档案标识统计。</p>
      </footer>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '../src/api/request'
// [AI-FEATURE-BEGIN]
import { auth, can } from '../src/auth'
import AiForecastPanel from '../src/components/AiForecastPanel.vue'
// [AI-FEATURE-END]
import RatingStars from '../src/components/RatingStars.vue'

const router = useRouter()

function localDate(d = new Date()) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
function daysBefore(days: number) {
  const d = new Date()
  d.setDate(d.getDate() - (days - 1))
  return localDate(d)
}

const quickRanges = [
  { key: '7d', label: '近 7 天' },
  { key: '30d', label: '近 30 天' },
  { key: 'month', label: '本月' }
]
const startDate = ref(daysBefore(30))
const endDate = ref(localDate())
const mealType = ref('')
const orgName = ref('')
const healthTagId = ref('')
const plannedQuantity = ref<number | string | null>(null)
const loading = ref(false)
const exporting = ref(false)
const loadingSim = ref(false)
const error = ref('')
const simError = ref('')
const dash = ref<any>(null)
const sim = ref<any>(null)
const appliedParams = ref<any>(null)
const canSimulate = can('stats:simulate')
const canExport = can('stats:export')
// [AI-FEATURE-BEGIN]
const aiEnabled = computed(() => auth.user?.aiEnabled === true)
// [AI-FEATURE-END]

const overview = computed(() => dash.value?.overview || {})
const base = computed(() => dash.value?.baseData || {})
const dishStats = computed(() => dash.value?.dishStats || {})
const dailyTrend = computed<any[]>(() => dash.value?.dailyTrend || [])
const mealDistribution = computed<any[]>(() => dash.value?.mealDistribution || [])
const statusDistribution = computed<any[]>(() => dash.value?.statusDistribution || [])
const communityStats = computed<any[]>(() => dash.value?.communityStats || [])
const healthTagStats = computed<any[]>(() => dash.value?.healthTagStats || [])
const topDishes = computed<any[]>(() => dishStats.value.topDishes || [])
const dishCategories = computed<any[]>(() => dishStats.value.categories || [])
const nutrition = computed<any>(() => dishStats.value.nutrition || {})
const communities = computed<string[]>(() => dash.value?.options?.communities || [])
const tagOptions = computed<any[]>(() => dash.value?.options?.tags || [])
const statusTotal = computed(() => statusDistribution.value.reduce((sum, s) => sum + Number(s.count || 0), 0))
const maxDishServings = computed(() => Math.max(1, ...topDishes.value.map(d => Number(d.servings || 0))))
const palette = ['#1f4e79', '#2f9e8f', '#e3a04d', '#7b6fd0', '#d6787e', '#5c9bd5', '#88a94a']

function fmtInt(v: any) {
  return Number(v || 0).toLocaleString('zh-CN')
}
function fmtMoney(v: any) {
  return Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}
function fmtPct(v: any) {
  return `${(Number(v || 0) * 100).toFixed(1)}%`
}
function pctWidth(v: any) {
  return `${Math.max(0, Math.min(100, Number(v || 0) * 100)).toFixed(2)}%`
}
function statusColor(status: string) {
  return ({ CREATED: '#d79a3c', PREPARING: '#3f81bd', DELIVERING: '#7969c7', DELIVERED: '#4c9aa5', COMPLETED: '#2f9e79', CANCELED: '#c65d5d' } as Record<string, string>)[status] || '#a0aec0'
}
function recipeColor(status: string) {
  return ({ DRAFT: '#a0aec0', WAIT_CONFIRM: '#d79a3c', CONFIRMED: '#3f81bd', PUBLISHED: '#2f9e79', REVOKED: '#c65d5d' } as Record<string, string>)[status] || '#a0aec0'
}
function mealLabel(code: string) {
  return ({ BREAKFAST: '早餐', LUNCH: '午餐', DINNER: '晚餐' } as Record<string, string>)[code] || code || '全部餐次'
}

const activeQuick = computed(() => {
  if (startDate.value === daysBefore(7) && endDate.value === localDate()) return '7d'
  if (startDate.value === daysBefore(30) && endDate.value === localDate()) return '30d'
  const now = new Date()
  if (startDate.value === localDate(new Date(now.getFullYear(), now.getMonth(), 1)) && endDate.value === localDate()) return 'month'
  return ''
})

const activeFilterText = computed(() => {
  const p = appliedParams.value
  if (!p) return ''
  const tag = tagOptions.value.find(t => String(t.id) === String(p.healthTagId))
  return [
    `${p.startDate} 至 ${p.endDate}`,
    p.mealType ? mealLabel(p.mealType) : '全部餐次',
    p.orgName || '全部社区',
    tag ? `适用人群：${tag.tagName}` : '全部人群'
  ].join('　｜　')
})

const kpis = computed(() => {
  const o = overview.value
  return [
    { label: '有效订单', value: fmtInt(o.validOrderCount), unit: '单', tone: 'blue', hint: `已取消 ${fmtInt(o.canceledOrderCount)} 单 · 取消率 ${fmtPct(o.cancelRate)}` },
    { label: '有效餐份', value: fmtInt(o.totalQuantity), unit: '份', tone: 'teal', hint: `特殊人群餐 ${fmtInt(o.specialQuantity)} 份 · 占比 ${fmtPct(o.specialQuantityRate)}` },
    { label: '订餐居民', value: fmtInt(o.serviceResidentCount), unit: '人', tone: 'sky', hint: `平均客单价 ¥${fmtMoney(o.avgOrderAmount)}` },
    { label: '销售额', value: fmtMoney(o.revenue), unit: '元', tone: 'blue', hint: '口径：有效订单售价合计' },
    { label: '估算食材成本', value: fmtMoney(o.estimatedCost), unit: '元', tone: 'amber', hint: '按当前食谱成本 × 订单份数估算' },
    { label: '估算毛利', value: fmtMoney(o.grossProfit), unit: '元', tone: 'green', hint: `估算毛利率 ${fmtPct(o.grossMargin)}（售价 − 估算成本）` },
    { label: '订单完成率', value: fmtPct(o.completionRate), unit: '', tone: 'green', hint: '已完成订单 ÷ 有效订单' },
    { label: '订单取消率', value: fmtPct(o.cancelRate), unit: '', tone: 'red', hint: '已取消订单 ÷ 全部订单' }
  ]
})

const nutrientItems = computed(() => {
  const n = nutrition.value
  const fmt = (v: any) => v == null ? '--' : Number(v).toFixed(1)
  return [
    { label: '热量', value: fmt(n.kcal), unit: 'kcal' },
    { label: '蛋白质', value: fmt(n.protein), unit: 'g' },
    { label: '脂肪', value: fmt(n.fat), unit: 'g' },
    { label: '碳水', value: fmt(n.carb), unit: 'g' },
    { label: '钠', value: fmt(n.sodium), unit: 'mg' },
    { label: '膳食纤维', value: fmt(n.fiber), unit: 'g' }
  ]
})

const satisfaction = computed<any>(() => dash.value?.satisfaction || {})
const satisfactionDimensions = computed<any[]>(() => {
  const sub = satisfaction.value.subScores || {}
  return ['taste', 'portion', 'freshness', 'service'].map(k => sub[k]).filter(Boolean)
})
const latestReviewAt = computed(() => satisfaction.value.recent?.[0]?.createdAt || satisfaction.value.details?.[0]?.createdAt || '')
const negativeReviews = computed<any[]>(() => {
  const order: Record<string, number> = { PENDING: 0, IN_PROGRESS: 1, RESOLVED: 2, CLOSED: 3 }
  return [...(satisfaction.value.details || [])]
    .filter((r: any) => r.negative)
    .sort((a: any, b: any) => {
      const rank = (order[a.handlingStatus] ?? 9) - (order[b.handlingStatus] ?? 9)
      return rank !== 0 ? rank : String(b.createdAt || '').localeCompare(String(a.createdAt || ''))
    })
    .slice(0, 6)
})

function fmtScore(v: any) {
  return v === null || v === undefined ? '—' : Number(v).toFixed(2)
}
function satBarWidth(v: any) {
  return `${Math.max(0, Math.min(100, Number(v || 0) / 5 * 100)).toFixed(1)}%`
}
function satStatusClass(code: string) {
  return ({ PENDING: 'pending', IN_PROGRESS: 'progress', RESOLVED: 'resolved', CLOSED: 'closed' } as Record<string, string>)[code] || 'neutral'
}
function goReviews(reviewId?: number) {
  router.push({ path: '/reviews', query: reviewId ? { reviewId: String(reviewId) } : {} })
}

const trendChart = computed(() => {
  const rows = dailyTrend.value
  const width = 820, height = 250, left = 44, right = 16, top = 18, bottom = 34, baseY = height - bottom
  const n = rows.length
  const maxValue = Math.max(1, ...rows.map(r => Math.max(Number(r.totalQuantity || 0), Number(r.orderCount || 0))))
  const xAt = (i: number) => n <= 1 ? left + (width - left - right) / 2 : left + i * (width - left - right) / (n - 1)
  const yAt = (v: any) => baseY - (Number(v || 0) / maxValue) * (baseY - top)
  const qty = rows.map((r, i) => `${xAt(i).toFixed(1)},${yAt(r.totalQuantity).toFixed(1)}`)
  const orders = rows.map((r, i) => `${xAt(i).toFixed(1)},${yAt(r.orderCount).toFixed(1)}`)
  const area = n ? `M ${xAt(0).toFixed(1)} ${baseY} L ${qty.join(' L ')} L ${xAt(n - 1).toFixed(1)} ${baseY} Z` : ''
  const steps = Math.min(4, maxValue)
  const grid = Array.from({ length: steps + 1 }, (_, i) => {
    const value = Math.round(maxValue * i / steps)
    return { label: value, y: Number(yAt(value).toFixed(1)) }
  })
  const tickCount = Math.min(6, n)
  const indices = [...new Set(Array.from({ length: tickCount }, (_, k) =>
    n <= 1 ? 0 : Math.round(k * (n - 1) / Math.max(1, tickCount - 1))))]
  const xTicks = indices.map(i => ({ x: xAt(i), label: String(rows[i].date).slice(5) }))
  const dots = rows.map((r, i) => ({
    x: xAt(i), qy: yAt(r.totalQuantity), oy: yAt(r.orderCount),
    title: `${r.date}：${r.orderCount} 单 · ${r.totalQuantity} 份 · 销售额 ¥${fmtMoney(r.revenue)}`
  }))
  return {
    width, height, left, right, baseY, grid, xTicks,
    qtyPoints: qty.join(' '), orderPoints: orders.join(' '), area,
    showDots: n <= 45, dots
  }
})

async function load() {
  error.value = ''
  if (!startDate.value || !endDate.value) { error.value = '请选择完整的开始日期和结束日期'; return }
  if (startDate.value > endDate.value) { error.value = '开始日期不能晚于结束日期'; return }
  const params: any = {
    startDate: startDate.value,
    endDate: endDate.value,
    mealType: mealType.value || undefined,
    orgName: orgName.value || undefined,
    healthTagId: healthTagId.value || undefined
  }
  loading.value = true
  try {
    const res: any = await request.get('/api/stats/dashboard', { params })
    dash.value = res.data
    appliedParams.value = { ...params }
    sim.value = null
    simError.value = ''
  } catch (e: any) {
    error.value = e.message || '统计看板加载失败'
  } finally {
    loading.value = false
  }
}

function search() {
  load()
}

function applyQuick(key: string) {
  if (key === '7d') startDate.value = daysBefore(7)
  else if (key === '30d') startDate.value = daysBefore(30)
  else {
    const now = new Date()
    startDate.value = localDate(new Date(now.getFullYear(), now.getMonth(), 1))
  }
  endDate.value = localDate()
  load()
}

async function exportXlsx() {
  error.value = ''
  if (!appliedParams.value) { error.value = '请先查询统计后再导出'; return }
  exporting.value = true
  try {
    const result: any = await request.get('/api/stats/export', {
      params: { type: 'dashboard', ...appliedParams.value },
      responseType: 'blob'
    })
    const blobData = result instanceof Blob ? result : result?.data instanceof Blob ? result.data : null
    if (!blobData) throw new Error('导出失败：未返回文件数据')
    if (blobData.type.includes('json')) {
      const text = await blobData.text()
      let msg = '导出失败'
      try { msg = JSON.parse(text).msg || JSON.parse(text).message || msg } catch { /* 非 JSON 错误体 */ }
      throw new Error(msg)
    }
    const url = URL.createObjectURL(blobData)
    const a = document.createElement('a')
    const p = appliedParams.value
    a.href = url
    a.download = `统计看板-${p.startDate === p.endDate ? p.startDate : `${p.startDate}至${p.endDate}`}.xlsx`
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (e: any) {
    error.value = e.message || '导出失败'
  } finally {
    exporting.value = false
  }
}

async function simulate() {
  simError.value = ''
  if (!startDate.value || !endDate.value) { simError.value = '请选择完整的开始日期和结束日期'; return }
  if (startDate.value > endDate.value) { simError.value = '开始日期不能晚于结束日期'; return }
  const planned = plannedQuantity.value === null || plannedQuantity.value === '' as any ? undefined : Number(plannedQuantity.value)
  if (planned !== undefined && (!Number.isFinite(planned) || planned < 0)) { simError.value = '计划订餐量不能为负数'; return }
  loadingSim.value = true
  try {
    const res: any = await request.get('/api/stats/simulation', {
      params: {
        startDate: startDate.value,
        endDate: endDate.value,
        mealType: mealType.value || 'LUNCH',
        plannedQuantity: planned
      }
    })
    sim.value = res.data
  } catch (e: any) {
    simError.value = e.message || '备餐能力评估失败'
  } finally {
    loadingSim.value = false
  }
}

function printPage() {
  window.print()
}

onMounted(load)
</script>

<style scoped>
.stats-page { display: flex; flex-direction: column; gap: 16px; max-width: 1600px; margin: 0 auto; }
h3 { margin: 0 0 4px; color: #1f4e79; }
h4 { margin: 0; color: #24425c; font-size: 17px; }
h5 { margin: 0 0 12px; color: #33506a; font-size: 15px; }
p { margin: 0; }
.filter-card { padding: 18px 20px 16px; }
.filter-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 14px; }
.filter-head p, .section-head p, .nutrition-head p { color: #728096; font-size: 13px; line-height: 1.6; }
.updated { color: #8291a5; font-size: 12px; white-space: nowrap; padding-top: 4px; }
.quick-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 12px; }
.quick-label { color: #6d7e93; font-size: 13px; }
.quick-btn { padding: 4px 12px; font-size: 13px; }
.quick-btn.active { background: #eaf2f8; font-weight: 600; }
.filters { display: flex; align-items: flex-end; flex-wrap: wrap; gap: 12px; }
.field { display: flex; flex-direction: column; gap: 5px; font-size: 12px; color: #65778d; }
.field input, .field select { border: 1px solid #cbd5df; border-radius: 4px; padding: 7px 9px; min-height: 34px; background: #fff; color: #2d4054; font-family: inherit; font-size: 13px; }
.field select { min-width: 128px; }
.field input[type="number"] { width: 150px; }
.filter-actions { display: flex; gap: 8px; flex-wrap: wrap; margin-left: auto; }
button:disabled { opacity: .55; cursor: not-allowed; }
.primary-btn { min-width: 84px; }
.applied-note { margin-top: 12px; color: #6f8095; font-size: 12px; background: #f4f8fb; border-radius: 4px; padding: 7px 10px; }
.alert-box { padding: 10px 12px; background: #fff3f2; border: 1px solid #f3c4c0; border-radius: 5px; }
.loading-box { text-align: center; padding: 42px; color: #60758d; }
.print-summary { display: none; }

.kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; }
.kpi-card { position: relative; overflow: hidden; padding: 16px 18px 15px; border-top: 3px solid #1f4e79; }
.kpi-card.teal { border-top-color: #2f9e8f; }
.kpi-card.sky { border-top-color: #4f90c9; }
.kpi-card.green { border-top-color: #2f9e79; }
.kpi-card.amber { border-top-color: #d99a43; }
.kpi-card.red { border-top-color: #c65d5d; }
.kpi-label { color: #65778d; font-size: 13px; margin-bottom: 8px; }
.kpi-value { color: #1c3550; font-size: 28px; font-weight: 700; line-height: 1.1; letter-spacing: -.5px; }
.kpi-value small { font-size: 13px; font-weight: 400; color: #70839a; margin-left: 5px; letter-spacing: 0; }
.kpi-hint { margin-top: 10px; color: #8190a3; font-size: 12px; line-height: 1.5; }

.trend-row { display: grid; grid-template-columns: minmax(0, 1.65fr) minmax(330px, 1fr); gap: 16px; align-items: stretch; }
.chart-card { min-width: 0; }
.section-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; margin-bottom: 12px; }
.legend { display: flex; gap: 14px; align-items: center; color: #6e8095; font-size: 12px; white-space: nowrap; padding-top: 3px; }
.dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 5px; vertical-align: 1px; }
.dot.blue { background: #1f4e79; }
.dot.teal { background: #2f9e8f; }
.chart-wrap { width: 100%; }
.chart-wrap svg { display: block; width: 100%; height: auto; overflow: visible; }
.grid-line { stroke: #e5ecf2; stroke-width: 1; }
.axis-text { fill: #7b8b9f; font-size: 11px; font-family: "Microsoft YaHei", Arial, sans-serif; }
.empty-box { padding: 28px 16px; border-radius: 6px; text-align: center; color: #7e8ea1; font-size: 13px; background: #f5f8fb; border: 1px dashed #d6e0e9; }
.empty-box.small { padding: 18px 12px; font-size: 12px; }
.daily-detail { margin-top: 8px; border-top: 1px solid #edf1f5; padding-top: 8px; }
.daily-detail summary { cursor: pointer; color: #2b658f; font-size: 13px; padding: 4px 0; }
.side-stack { display: flex; flex-direction: column; gap: 16px; min-width: 0; }
.side-stack > article { flex: 1; }
.meal-list { display: flex; flex-direction: column; gap: 16px; margin-top: 4px; }
.meal-main, .meal-foot, .tag-head, .category-head, .progress-head, .mini-bar-row { display: flex; justify-content: space-between; align-items: center; gap: 10px; }
.meal-name { font-size: 14px; color: #2f465d; font-weight: 600; }
.meal-numbers, .meal-foot, .tag-row > div > span:last-child { color: #77899d; font-size: 12px; }
.meal-foot { margin-top: 5px; }
.bar-track { height: 8px; background: #edf2f6; border-radius: 99px; overflow: hidden; margin-top: 7px; }
.bar-fill { height: 100%; border-radius: 99px; background: #1f4e79; transition: width .3s ease; }
.meal-dot-BREAKFAST, .meal-fill-BREAKFAST { background: #d99a43; }
.meal-dot-LUNCH, .meal-fill-LUNCH { background: #3f81bd; }
.meal-dot-DINNER, .meal-fill-DINNER { background: #7b6fd0; }
.teal-fill { background: #2f9e8f; }
.stacked-bar { display: flex; width: 100%; height: 12px; border-radius: 99px; overflow: hidden; background: #edf2f6; gap: 1px; }
.stacked-bar span { display: block; height: 100%; min-width: 2px; }
.status-bar { margin: 8px 0 14px; }
.status-list { display: flex; flex-direction: column; gap: 10px; }
.status-row { display: grid; grid-template-columns: 1fr auto 62px; align-items: center; gap: 8px; font-size: 13px; color: #435a70; }
.status-name { min-width: 70px; }
.status-count { color: #546c84; }
.status-share { color: #8291a5; text-align: right; font-size: 12px; }

.two-col { display: grid; grid-template-columns: minmax(0, 1.4fr) minmax(340px, 1fr); gap: 16px; align-items: start; }
.scroll-box { width: 100%; overflow-x: auto; }
.data-table { width: 100%; border-collapse: collapse; background: transparent; font-size: 13px; }
.data-table th { text-align: left; background: #f2f6fa; color: #536c85; font-weight: 600; font-size: 12px; padding: 9px 10px; white-space: nowrap; border-bottom: 1px solid #e2eaf1; }
.data-table td { padding: 10px; border-bottom: 1px solid #edf1f5; color: #30475e; vertical-align: middle; white-space: nowrap; }
.data-table tbody tr:last-child td { border-bottom: none; }
.data-table tbody tr:hover td { background: #f8fbfd; }
.data-table.compact td, .data-table.compact th { padding: 7px 9px; }
.data-table tr.muted td { color: #8c9aab; }
.community-table td:first-child { color: #203e5a; }
.tag-list { display: flex; flex-direction: column; gap: 17px; margin-top: 4px; }
.tag-row { font-size: 13px; color: #435a70; }
.tag-row > div > span:last-child { color: #6d8298; }
.rank-dot { display: inline-flex; width: 20px; height: 20px; border-radius: 50%; align-items: center; justify-content: center; background: #e8f1f7; color: #2b5a83; font-size: 11px; font-weight: 700; margin-right: 7px; }
.tag-name { font-weight: 600; color: #314d66; }

.dish-section { display: flex; flex-direction: column; gap: 4px; }
.dish-grid { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(280px, 1fr); gap: 28px; align-items: start; }
.dish-table td { white-space: nowrap; }
.rank-badge { display: inline-flex; width: 22px; height: 22px; border-radius: 50%; align-items: center; justify-content: center; background: #edf2f6; color: #677b90; font-size: 12px; font-weight: 600; }
.rank-badge.top3 { background: #e4eef6; color: #1f5b8a; }
.category-pill { display: inline-block; background: #eef5f8; color: #3c6e82; border-radius: 99px; padding: 2px 9px; font-size: 12px; }
.mini-bar-row { gap: 8px; font-size: 12px; color: #4e6780; }
.mini-track { width: 72px; height: 5px; border-radius: 99px; background: #eaf0f5; overflow: hidden; }
.mini-track span { display: block; height: 100%; border-radius: 99px; background: #3f81bd; }
.category-list { display: flex; flex-direction: column; gap: 15px; margin-top: 4px; }
.category-row .category-head { font-size: 13px; color: #405970; }
.category-row .category-head strong { font-weight: 500; color: #73879c; font-size: 12px; }
.nutrition-block { border-top: 1px solid #eaf0f5; margin-top: 22px; padding-top: 18px; }
.nutrition-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 15px; margin-bottom: 12px; }
.nutrition-head h5 { margin-bottom: 4px; }
.nutrition-head p { margin: 0; }
.coverage-text { white-space: nowrap; color: #40748b; font-size: 12px; background: #edf6f5; padding: 5px 9px; border-radius: 4px; }
.nutrition-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; }
.nutrient-card { background: #f6fafb; border: 1px solid #e4eef0; border-radius: 6px; padding: 12px 12px 10px; display: flex; flex-direction: column; gap: 7px; }
.nutrient-label { color: #6c8294; font-size: 12px; }
.nutrient-value { color: #205263; font-size: 21px; font-weight: 600; line-height: 1.1; }
.nutrient-value small { color: #7793a0; font-size: 11px; font-weight: 400; margin-left: 4px; }

.satisfaction-head { align-items: flex-start; gap: 16px; margin-bottom: 14px; }
.satisfaction-link { flex: none; white-space: nowrap; padding: 7px 12px; }
.sat-overview { display: grid; grid-template-columns: 220px minmax(0, 1fr) minmax(270px, .9fr); gap: 22px; align-items: stretch; }
.sat-score-block { display: flex; flex-direction: column; align-items: flex-start; gap: 7px; padding: 14px 16px; border: 1px solid #e1ecf4; border-radius: 8px; background: #f5f9fc; }
.sat-kicker { color: #67839a; font-size: 12px; }
.sat-main { display: flex; align-items: baseline; gap: 5px; color: #7a90a4; font-size: 13px; }
.sat-main strong { color: #1e5274; font-size: 38px; font-weight: 650; line-height: 1.05; }
.sat-meta { color: #567189; font-size: 12px; line-height: 1.55; }
.sat-latest { color: #8799aa; font-size: 11px; line-height: 1.5; }
.sat-dimension-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px 20px; align-content: center; }
.sat-dimension { min-width: 0; }
.sat-dimension-head { display: flex; justify-content: space-between; align-items: baseline; gap: 8px; color: #48657e; font-size: 13px; }
.sat-dimension-head strong { color: #1f587d; font-size: 14px; }
.sat-bar { height: 6px; border-radius: 99px; background: #ebf1f6; overflow: hidden; margin: 7px 0 5px; }
.sat-bar span { display: block; height: 100%; border-radius: 99px; background: linear-gradient(90deg, #4b8dc0, #3ca797); transition: width .25s ease; }
.sat-dimension small { color: #8797a8; font-size: 11px; }
.sat-quality { display: flex; flex-direction: column; gap: 6px; padding: 11px 14px; border: 1px solid #e6edf3; border-radius: 8px; background: #f8fafc; }
.sat-quality-title { color: #36566f; font-size: 13px; font-weight: 600; margin-bottom: 2px; }
.sat-quality-row { display: grid; grid-template-columns: minmax(0, 1fr) auto 72px; align-items: center; gap: 8px; color: #647b90; font-size: 12px; }
.sat-quality-row strong { color: #36566f; font-size: 13px; text-align: right; }
.sat-quality-row small { color: #8798a9; font-size: 11px; text-align: right; }
.sat-quality-row.good strong { color: #218162; }
.sat-quality-row.bad strong { color: #b64d42; }
.sat-quality-row.pending strong { color: #b16d17; }
.sat-quality-row.resolved strong { color: #267664; }
.sat-quality-row.neutral strong { color: #677c91; }
.sat-negative-block { border-top: 1px solid #eaf0f5; margin-top: 18px; padding-top: 15px; }
.sat-negative-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 10px; }
.sat-negative-head h5 { margin: 0 0 3px; font-size: 14px; color: #31526d; }
.sat-negative-head p { color: #8194a6; font-size: 12px; margin: 0; }
.small-link { flex: none; white-space: nowrap; padding: 5px 9px; font-size: 12px; }
.neg-list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.neg-item { min-width: 0; border: 1px solid #e4edf4; border-left: 3px solid #da8b7e; border-radius: 6px; background: #fffdfc; padding: 10px 12px; }
.neg-top { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.neg-info { display: flex; align-items: center; flex-wrap: wrap; gap: 5px 7px; min-width: 0; }
.neg-info strong { color: #9f493e; font-size: 13px; }
.neg-info time { color: #92a1b0; font-size: 11px; white-space: nowrap; }
.sat-status { display: inline-flex; border-radius: 99px; padding: 2px 7px; font-size: 11px; white-space: nowrap; background: #eef2f5; color: #61788d; }
.sat-status.pending { background: #fff0df; color: #a35e15; }
.sat-status.progress { background: #e6f1fb; color: #256c9e; }
.sat-status.resolved { background: #e7f6ef; color: #237b5d; }
.sat-status.closed, .sat-status.neutral { background: #edf1f4; color: #6f8192; }
.sat-anon { border-radius: 4px; padding: 1px 5px; font-size: 11px; color: #2c7c81; background: #e8f6f4; }
.neg-comment { margin: 7px 0 5px; color: #425d74; font-size: 13px; line-height: 1.65; white-space: pre-wrap; word-break: break-word; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.neg-tags { display: flex; flex-wrap: wrap; gap: 5px; }
.neg-tags span { border-radius: 99px; padding: 1px 7px; font-size: 11px; color: #377669; background: #eff8f5; border: 1px solid #d2eae1; }
.neg-tags span.negative { color: #a65042; background: #fff3ef; border-color: #f1d7cf; }

.base-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 20px; }
.base-tile { padding: 14px 15px; background: #f7fafc; border: 1px solid #e8eef4; border-radius: 6px; }
.base-tile > span { display: block; font-size: 12px; color: #6b8096; margin-bottom: 6px; }
.base-tile strong { font-size: 24px; color: #234763; }
.base-tile strong small { font-size: 12px; font-weight: 400; color: #75899d; margin-left: 3px; }
.base-tile p { color: #7f8fa2; font-size: 12px; line-height: 1.6; margin-top: 5px; }
.base-progress-row { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 28px; padding-top: 17px; border-top: 1px solid #edf1f5; }
.progress-head { font-size: 13px; color: #405970; margin-bottom: 1px; }
.progress-head strong { color: #25516c; }
.progress-item p { color: #8593a4; font-size: 12px; margin-top: 7px; }
.recipe-legend { display: flex; flex-wrap: wrap; gap: 8px 14px; margin-top: 10px; font-size: 12px; color: #73869a; }
.recipe-legend .dot { width: 7px; height: 7px; }

.sim-card, .simulation-card { }
.sim-head { align-items: center; margin-bottom: 8px; }
.sim-controls { display: flex; align-items: flex-end; gap: 12px; flex-wrap: wrap; padding: 5px 0 2px; }
.sim-hint { color: #8190a3; font-size: 12px; padding-bottom: 8px; }
.sim-result-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; background: #f5f9fc; border-radius: 5px; padding: 10px 12px; margin-top: 12px; font-size: 13px; color: #526a81; }
.sim-ok { color: #217d62; }
.sim-bad { color: #c14e45; }
.sim-metrics { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; margin-top: 12px; }
.sim-metrics div { background: #f7fafc; border: 1px solid #e9eff4; border-radius: 5px; padding: 10px 12px; }
.sim-metrics span { display: block; font-size: 12px; color: #7b8da0; margin-bottom: 4px; }
.sim-metrics strong { font-size: 18px; color: #2a4c67; }
.sim-warning { margin-top: 10px; font-size: 13px; color: #b66b19; }
.simulation-card .data-table { margin-top: 12px; }
.stats-note { color: #8593a4; font-size: 12px; line-height: 1.8; padding: 2px 4px 10px; }

@media (max-width: 1180px) {
  .trend-row, .two-col { grid-template-columns: 1fr; }
  .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .dish-grid { grid-template-columns: 1fr; gap: 20px; }
  .sim-metrics { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .nutrition-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .base-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .sat-overview { grid-template-columns: 220px minmax(0, 1fr); }
  .sat-quality { grid-column: 1 / -1; }
}
@media (max-width: 680px) {
  .filter-actions { margin-left: 0; }
  .kpi-grid { grid-template-columns: 1fr; }
  .base-grid, .base-progress-row { grid-template-columns: 1fr; }
  .nutrition-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .sim-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .legend { display: none; }
  .satisfaction-head, .sat-negative-head { flex-direction: column; align-items: flex-start; }
  .sat-overview { grid-template-columns: 1fr; }
  .sat-dimension-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .neg-list { grid-template-columns: 1fr; }
}
@media print {
  .no-print, .filter-card { display: none !important; }
  .stats-page { max-width: none; gap: 10px; }
  .print-summary { display: block; font-size: 15px; color: #1f4e79; font-weight: 600; }
  .card { box-shadow: none !important; border: 1px solid #dbe4ec !important; break-inside: avoid; }
  .trend-row, .two-col { grid-template-columns: minmax(0, 1.65fr) minmax(330px, 1fr); }
  .kpi-grid { grid-template-columns: repeat(4, minmax(0, 1fr)); }
  .kpi-value { font-size: 22px; }
  .daily-detail { display: none; }
  .stats-page { color-adjust: exact; -webkit-print-color-adjust: exact; print-color-adjust: exact; }
}
</style>
<style>
@media print {
  .topbar { display: none !important; }
  body { background: #fff !important; }
}
</style>

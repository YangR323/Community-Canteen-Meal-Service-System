package com.canteen.service;

import com.canteen.common.BizException;
import com.canteen.common.ExcelUtil;
import com.canteen.common.ImportParseException;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Nutrition;
import com.canteen.entity.Resident;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 基础数据批量导入：支持 Excel（xlsx/xls）与分隔文本（逗号、分号、顿号、制表符、换行）自动识别。
 * preview 只解析校验不落库；commit 全量原子写入（任一行失败则整批不写入）并返回成功数与失败明细。
 */
@Service
public class BaseImportService {

    public static final String RESIDENT = "resident";
    public static final String TAG = "tag";
    public static final String DISH = "dish";
    public static final String NUTRITION = "nutrition";
    private static final int MAX_ROWS = 500;
    private static final Pattern PHONE = Pattern.compile("^1\\d{10}$");
    private static final Pattern TAG_CODE = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final Set<String> BOOL_TRUE = Set.of("是", "1", "true", "yes", "y", "特殊", "需要");
    private static final Set<String> BOOL_FALSE = Set.of("否", "0", "false", "no", "n", "普通", "不需要");

    private final BaseDataService dataService;

    public BaseImportService(BaseDataService dataService) {
        this.dataService = dataService;
    }

    /** 列定义：key 为内部字段名，label 为中文列名，aliases 为可识别的表头别名，example 为示例值。 */
    private record Col(String key, String label, boolean required, String example, String... aliases) {
        boolean matches(String head) {
            String h = head == null ? "" : head.trim().toLowerCase(Locale.ROOT);
            if (h.equals(label.toLowerCase(Locale.ROOT)) || h.equals(key.toLowerCase(Locale.ROOT))) {
                return true;
            }
            for (String a : aliases) {
                if (h.equals(a.trim().toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final List<Col> RESIDENT_COLS = List.of(
            new Col("name", "姓名", true, "张三", "名字", "居民姓名"),
            new Col("phone", "手机号", true, "13800000001", "手机", "手机号码", "电话", "联系方式"),
            new Col("orgName", "所属社区", false, "幸福社区", "社区", "社区名称"),
            new Col("healthTagIds", "健康标签ID", false, "1,2", "健康标签", "标签ID", "标签"),
            new Col("tabooFoods", "忌口食物", false, "海鲜", "忌口", "忌口食物/过敏原"),
            new Col("tastePref", "口味偏好", false, "清淡", "口味"),
            new Col("dailyBudget", "单餐预算", false, "30", "预算", "每日预算"),
            new Col("specialPopulation", "是否特殊人群", false, "否", "特殊人群")
    );

    private static final List<Col> TAG_COLS = List.of(
            new Col("tagCode", "标签编码", true, "HYPERTENSION", "编码"),
            new Col("tagName", "标签名称", true, "高血压", "名称", "标签名"),
            new Col("minKcal", "最低热量", false, "1600", "热量下限"),
            new Col("maxKcal", "最高热量", false, "2000", "热量上限"),
            new Col("forbiddenIngredients", "禁忌食材", false, "肥肉,内脏", "禁忌", "忌口食材"),
            new Col("maxCost", "成本上限", false, "25", "成本限制", "最高成本"),
            new Col("needNutritionistConfirm", "需营养师确认", false, "否", "需要营养师确认", "营养师确认"),
            new Col("remark", "备注", false, "说明"),
            new Col("minProtein", "蛋白质下限", false, "20", "总蛋白质下限", "蛋白质下限(g)"),
            new Col("maxProtein", "蛋白质上限", false, "40", "总蛋白质上限", "蛋白质上限(g)"),
            new Col("minFat", "脂肪下限", false, "10", "总脂肪下限", "脂肪下限(g)"),
            new Col("maxFat", "脂肪上限", false, "25", "总脂肪上限", "脂肪上限(g)"),
            new Col("minCarb", "碳水下限", false, "40", "总碳水下限", "碳水下限(g)"),
            new Col("maxCarb", "碳水上限", false, "90", "总碳水上限", "碳水上限(g)"),
            new Col("minSodium", "钠下限", false, "200", "总钠下限", "钠下限(mg)"),
            new Col("maxSodium", "钠上限", false, "800", "总钠上限", "钠上限(mg)"),
            new Col("minFiber", "膳食纤维下限", false, "6", "总膳食纤维下限", "纤维下限(g)"),
            new Col("maxFiber", "膳食纤维上限", false, "20", "总膳食纤维上限", "纤维上限(g)")
    );

    private static final List<Col> DISH_COLS = List.of(
            new Col("dishName", "菜品名称", true, "清蒸鲈鱼", "菜品", "名称", "菜名"),
            new Col("category", "分类", true, "荤菜", "类别", "菜品分类"),
            new Col("ingredients", "食材", false, "鲈鱼,姜", "主要食材", "原料"),
            new Col("tabooTags", "忌口标签", false, "海鲜", "忌口", "过敏标签"),
            new Col("unitCost", "单份成本", false, "12", "成本", "单价"),
            new Col("capacityLimit", "限量", false, "100", "每日限量", "供应量")
    );

    private static final List<Col> NUTRITION_COLS = List.of(
            new Col("dishId", "菜品ID", true, "1", "菜品", "菜品编号"),
            new Col("kcal", "热量", true, "180", "热量(kcal)"),
            new Col("protein", "蛋白质", false, "22", "蛋白质(g)"),
            new Col("fat", "脂肪", false, "7.5", "脂肪(g)"),
            new Col("carb", "碳水", false, "2", "碳水化合物", "碳水化合物(g)"),
            new Col("sodium", "钠", false, "180", "钠(mg)"),
            new Col("fiber", "膳食纤维", false, "0.5", "膳食纤维(g)", "纤维")
    );

    private static final Map<String, List<Col>> COLS = Map.of(RESIDENT, RESIDENT_COLS, TAG, TAG_COLS, DISH, DISH_COLS, NUTRITION, NUTRITION_COLS);
    private static final Map<String, String> LABELS = Map.of(RESIDENT, "居民", TAG, "健康标签", DISH, "菜品", NUTRITION, "营养成分");
    private static final Map<String, String> TEXT_HINTS = Map.of(
            RESIDENT, "每行一条：姓名，手机号，所属社区，健康标签ID；如 张三，13800000001，幸福社区，1,2（一行多条时按“姓名，手机号，社区，标签”循环识别）",
            TAG, "每行一条：标签编码，标签名称，最低热量，最高热量，禁忌食材，成本上限，需营养师确认，备注，以及可选的蛋白质/脂肪/碳水/钠/膳食纤维各自总上下限；限制留空表示不限",
            DISH, "每行一条：菜品名称，分类，食材，忌口标签，单份成本，限量；如 清蒸鲈鱼，荤菜，鲈鱼,姜，海鲜，12，100",
            NUTRITION, "每行一条：菜品ID，热量，蛋白质，脂肪，碳水，钠，膳食纤维；如 1，180，22，7.5，2，180，0.5（已有营养的菜品会被覆盖更新）"
    );

    // ---------------- 接口入口 ----------------

    public Map<String, Object> preview(String type, String text, MultipartFile file) {
        String key = normalizeType(type);
        Parsed parsed = parse(key, text, file);
        return buildPreview(key, parsed);
    }

    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Map<String, Object> commit(String type, String text, MultipartFile file) {
        String key = normalizeType(type);
        Parsed parsed = parse(key, text, file);
        return commit(key, parsed.rows());
    }

    /** 直接按 JSON 记录批量导入，全量校验通过后原子写入。字段可用英文 key 或中文列名。 */
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Map<String, Object> commitRecords(String type, List<Map<String, Object>> records) {
        String key = normalizeType(type);
        if (records == null || records.isEmpty()) {
            throw new BizException(400, "没有可导入的数据");
        }
        if (records.size() > MAX_ROWS) {
            throw new BizException(400, "一次最多导入 " + MAX_ROWS + " 条，请分批导入");
        }
        List<Col> cols = COLS.get(key);
        List<Map<String, String>> rows = new ArrayList<>();
        for (Map<String, Object> record : records) {
            Map<String, String> row = new LinkedHashMap<>();
            for (Col c : cols) {
                Object v = record == null ? null : (record.containsKey(c.key()) ? record.get(c.key()) : record.get(c.label()));
                row.put(c.key(), scalar(v));
            }
            rows.add(row);
        }
        return commit(key, rows);
    }

    public void writeTemplate(String type, OutputStream out) {
        String key = normalizeType(type);
        List<Col> cols = COLS.get(key);
        List<String> header = cols.stream().map(Col::label).toList();
        List<List<Object>> rows = new ArrayList<>();
        rows.add(cols.stream().map(Col::example).map(v -> (Object) v).toList());
        ExcelUtil.write(out, LABELS.get(key) + "导入模板", header, rows);
    }

    private String normalizeType(String type) {
        String key = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        if (!COLS.containsKey(key)) {
            throw new BizException(400, "不支持的导入类型");
        }
        return key;
    }

    private record Parsed(List<Map<String, String>> rows, List<String> parseErrors) {
    }

    private Parsed parse(String key, String text, MultipartFile file) {
        boolean hasText = text != null && !text.isBlank();
        boolean hasFile = file != null && !file.isEmpty();
        if (hasText && hasFile) {
            throw new BizException(400, "文本与 Excel 文件只能二选一导入");
        }
        if (!hasText && !hasFile) {
            throw new BizException(400, "请粘贴要导入的文本，或上传 Excel 文件");
        }
        return hasFile ? readExcel(key, file) : readText(key, text);
    }

    // ---------------- Excel 解析 ----------------

    private Parsed readExcel(String type, MultipartFile file) {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".xlsx") && !name.endsWith(".xls")) {
            throw new BizException(400, "仅支持 Excel 文件（.xlsx / .xls）");
        }
        if (file.getSize() > 10L * 1024 * 1024) {
            throw new BizException(400, "Excel 文件不能超过 10MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw new BizException(400, "Excel 文件读取失败");
        }
        if (bytes.length < 4) {
            throw new ImportParseException("Excel 文件为空或已损坏");
        }
        String formatError = sniffExcel(bytes);
        if (formatError != null) {
            throw new ImportParseException(formatError);
        }
        List<Col> cols = COLS.get(type);
        List<Map<String, String>> rows = new ArrayList<>();
        List<String> parseErrors = new ArrayList<>();
        String[] fatal = new String[1];
        try {
            ExcelUtil.read(new ByteArrayInputStream(bytes), 1, (head, row) -> {
                if (fatal[0] != null || row == null || isBlankRow(row)) {
                    return;
                }
                Map<String, String> data = new LinkedHashMap<>();
                try {
                    if (head == null || head.isEmpty()) {
                        for (int i = 0; i < cols.size(); i++) {
                            data.put(cols.get(i).key(), "");
                        }
                        List<Integer> idx = new ArrayList<>(row.keySet());
                        idx.sort(Integer::compareTo);
                        for (int i = 0; i < Math.min(cols.size(), idx.size()); i++) {
                            data.put(cols.get(i).key(), clean(row.get(idx.get(i))));
                        }
                    } else {
                        Map<Integer, Col> colMap = new HashMap<>();
                        for (Map.Entry<Integer, String> e : head.entrySet()) {
                            for (Col c : cols) {
                                if (c.matches(e.getValue())) {
                                    colMap.put(e.getKey(), c);
                                    break;
                                }
                            }
                        }
                        if (colMap.isEmpty()) {
                            fatal[0] = "Excel 首行未识别为表头，请使用「下载模板」中的列名："
                                    + cols.stream().map(Col::label).reduce((a, b) -> a + "、" + b).orElse("");
                            return;
                        }
                        for (Col c : cols) {
                            data.put(c.key(), "");
                        }
                        for (Map.Entry<Integer, Col> e : colMap.entrySet()) {
                            data.put(e.getValue().key(), clean(row.get(e.getKey())));
                        }
                        List<String> missing = new ArrayList<>();
                        for (Col c : cols) {
                            if (c.required() && !colMap.containsValue(c)) {
                                missing.add(c.label());
                            }
                        }
                        if (!missing.isEmpty()) {
                            fatal[0] = "Excel 表头缺少必填列：" + String.join("、", missing) + "，请使用「下载模板」";
                            return;
                        }
                        if (hasIdentityColumn(type, colMap)) {
                            parseErrors.add("Excel 请只保留需要新增的记录（导入不会按 ID 覆盖已有数据）");
                            return;
                        }
                    }
                } catch (ImportParseException e) {
                    fatal[0] = e.getMessage();
                    return;
                }
                rows.add(data);
            });
        } catch (Exception e) {
            Throwable root = e;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            String msg = root.getMessage() == null ? "" : root.getMessage();
            if (msg.toLowerCase(Locale.ROOT).contains("password") || msg.contains("encrypt") || msg.contains("ciphered")) {
                throw new ImportParseException("Excel 文件已加密，请取消密码保护后重新导入");
            }
            throw new ImportParseException("Excel 解析失败，请确认文件未损坏且为标准 Excel 文件：" + (msg.isBlank() ? e.getClass().getSimpleName() : msg), e);
        }
        if (fatal[0] != null) {
            throw new ImportParseException(fatal[0]);
        }
        if (rows.size() > MAX_ROWS) {
            throw new BizException(400, "一次最多导入 " + MAX_ROWS + " 条，请分批导入");
        }
        return new Parsed(rows, parseErrors);
    }

    private boolean hasIdentityColumn(String type, Map<Integer, Col> colMap) {
        for (Col c : colMap.values()) {
            if (type.equals(NUTRITION) && c.key().equals("dishId")) {
                return false;
            }
            if (c.key().equals("id")) {
                return true;
            }
        }
        return false;
    }

    private String sniffExcel(byte[] b) {
        boolean zip = b.length >= 4 && b[0] == 'P' && b[1] == 'K' && (b[2] == 3 || b[2] == 5 || b[2] == 7);
        boolean ole = b.length >= 8 && (b[0] & 0xFF) == 0xD0 && (b[1] & 0xFF) == 0xCF && (b[2] & 0xFF) == 0x11 && (b[3] & 0xFF) == 0xE0;
        if (!zip && !ole) {
            return "文件不是有效的 Excel 文件（可能是改名为 .xlsx 的 CSV 或损坏文件），请用 Excel 另存为 .xlsx 后上传，或将内容直接粘贴到文本导入";
        }
        return null;
    }

    private boolean isBlankRow(Map<Integer, String> row) {
        for (String v : row.values()) {
            if (v != null && !v.isBlank()) {
                return false;
            }
        }
        return true;
    }

    // ---------------- 文本解析 ----------------

    /**
     * 读取粘贴文本：每行一条记录；行内字段可用全角/半角逗号、分号、顿号或制表符分隔。
     * 首行若为表头（列名匹配）会被跳过；以 # 或 // 开头的行视为注释。
     */
    private Parsed readText(String type, String raw) {
        String text = raw == null ? "" : raw.replace("\uFEFF", "");
        List<Col> cols = COLS.get(type);
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("#") && !t.startsWith("//")) {
                lines.add(t);
            }
        }
        if (lines.isEmpty()) {
            throw new BizException(400, "没有可导入的文本内容");
        }
        List<Map<String, String>> rows = new ArrayList<>();
        List<String> parseErrors = new ArrayList<>();
        int start = 0;
        if (isHeaderLine(lines.get(0), cols)) {
            start = 1;
        }
        if (lines.size() - start > MAX_ROWS) {
            throw new BizException(400, "一次最多导入 " + MAX_ROWS + " 条，请分批导入");
        }
        for (int li = start; li < lines.size(); li++) {
            String line = lines.get(li);
            String[] parts;
            if (line.indexOf('\t') >= 0) {
                parts = line.split("\t", -1);
            } else if (line.contains(",") || line.contains("，") || line.contains(";") || line.contains("；") || line.contains("、")) {
                parts = line.split("[,，;；、]+", -1);
            } else {
                // 纯空白分隔（空格/全角空格）：手机号等字段不含空格，可据此识别
                parts = line.trim().split("[\\s\u3000]+", -1);
            }
            // 居民输入常用前4列：姓名、手机号、所属社区、健康标签ID。
            // 健康标签ID 本身是逗号分隔的多值（如 1,2），解析文本时不要把后面的数字标签 2 错位到忌口食物。
            if (type.equals(RESIDENT) && cols.size() == 8 && parts.length >= 5 && parts[3].trim().matches("[0-9]+(?:,[0-9]+)*")) {
                int tagEnd = 4;
                while (tagEnd < parts.length && parts[tagEnd].trim().matches("[0-9]+")) tagEnd++;
                String[] merged = new String[parts.length - (tagEnd - 4)];
                System.arraycopy(parts, 0, merged, 0, 3);
                merged[3] = String.join(",", java.util.Arrays.copyOfRange(parts, 3, tagEnd));
                if (parts.length > tagEnd) System.arraycopy(parts, tagEnd, merged, 4, parts.length - tagEnd);
                parts = merged;
            }
            Map<String, String> data = new LinkedHashMap<>();
            if (parts.length > cols.size() && !(type.equals(RESIDENT) || type.equals(DISH) || type.equals(TAG))) {
                parseErrors.add("第" + (li + 1) + "行：字段数超出（模板共 " + cols.size() + " 列，当前 " + parts.length + " 列），若某字段本身含分隔符请改用 Excel 导入");
            }
            for (int i = 0; i < Math.min(parts.length, cols.size()); i++) {
                String v = clean(parts[i]);
                if (i == cols.size() - 1 && parts.length > cols.size()) {
                    // 最后一个多值列允许含分隔符（健康标签ID / 菜品食材 / 标签禁忌食材）；其余列需填满
                    StringBuilder sb = new StringBuilder(v);
                    for (int j = cols.size(); j < parts.length; j++) {
                        sb.append(",").append(clean(parts[j]));
                    }
                    v = sb.toString();
                }
                data.put(cols.get(i).key(), v);
            }
            rows.add(data);
        }
        return new Parsed(rows, parseErrors);
    }

    private boolean isHeaderLine(String line, List<Col> cols) {
        String[] parts = line.split("[,，;；、\t\\s\u3000]+", -1);
        int matches = 0;
        for (String part : parts) {
            for (Col c : cols) {
                if (c.matches(clean(part))) {
                    matches++;
                    break;
                }
            }
        }
        return matches >= 2 || (cols.size() == 2 && matches == 1);
    }

    // ---------------- 预览与提交 ----------------

    private Map<String, Object> buildPreview(String type, Parsed parsed) {
        List<Col> cols = COLS.get(type);
        List<Map<String, Object>> list = new ArrayList<>();
        List<String> errors = new ArrayList<>(parsed.parseErrors());
        boolean parseFailed = !parsed.parseErrors().isEmpty();
        int index = 0;
        for (Map<String, String> row : parsed.rows()) {
            index++;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("row", index);
            for (Col c : cols) {
                item.put(c.key(), row.getOrDefault(c.key(), ""));
            }
            String err = validate(type, row, null);
            item.put("error", err == null ? "" : err);
            item.put("valid", err == null);
            list.add(item);
            if (err != null) {
                errors.add("第" + index + "条：" + err);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put("typeLabel", LABELS.get(type));
        result.put("hint", TEXT_HINTS.get(type));
        result.put("total", parsed.rows().size());
        result.put("columns", cols.stream().map(c -> Map.of("key", c.key(), "label", c.label(), "required", c.required(), "example", c.example())).toList());
        result.put("rows", list);
        result.put("errors", errors);
        result.put("valid", errors.isEmpty() && !parsed.rows().isEmpty() && !parseFailed);
        return result;
    }

    private Map<String, Object> commit(String type, List<Map<String, String>> rows) {
        List<String> errors = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int index = 0;
        for (Map<String, String> row : rows) {
            index++;
            String err = validate(type, row, seen);
            if (err != null) {
                errors.add("第" + index + "条：" + err);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", rows.size());
        result.put("success", 0);
        result.put("failed", errors.size());
        result.put("errors", errors);
        result.put("allOrNothing", true);
        if (!errors.isEmpty()) {
            result.put("message", "共有 " + errors.size() + " 条未通过校验，本次未写入任何数据，请修正后重试");
            return result;
        }
        if (rows.isEmpty()) {
            result.put("message", "没有可导入的数据");
            return result;
        }
        applyAll(type, rows);
        result.put("success", rows.size());
        result.put("message", "导入成功 " + rows.size() + " 条" + LABELS.get(type) + "数据");
        return result;
    }

    private void applyAll(String type, List<Map<String, String>> rows) {
        switch (type) {
            case RESIDENT -> {
                for (Map<String, String> m : rows) {
                    Resident r = new Resident();
                    r.setName(m.get("name"));
                    r.setPhone(normalizePhone(m.get("phone")));
                    r.setOrgName(m.getOrDefault("orgName", ""));
                    // 规则引擎按 [,，、] 切分健康标签ID，这里统一为半角逗号，避免“1 2”之类的清理残留
                    String tagIds = m.getOrDefault("healthTagIds", "").replaceAll("[，、;；\\s]+", ",").replaceAll(",+", ",").replaceAll("^,|,$", "");
                    r.setHealthTagIds(tagIds);
                    r.setTabooFoods(m.getOrDefault("tabooFoods", ""));
                    r.setTastePref(m.getOrDefault("tastePref", ""));
                    r.setDailyBudget(parseDecimal(m.get("dailyBudget"), new BigDecimal("30.00")).setScale(2, RoundingMode.HALF_UP));
                    r.setSpecialPopulation(parseBool(m.getOrDefault("specialPopulation", "")) ? 1 : 0);
                    r.setStatus(1);
                    dataService.saveResident(r);
                }
            }
            case TAG -> {
                for (Map<String, String> m : rows) {
                    HealthTag t = new HealthTag();
                    t.setTagCode(m.get("tagCode"));
                    t.setTagName(m.get("tagName"));
                    t.setMinKcal(parseOptionalDecimal(m.get("minKcal")));
                    t.setMaxKcal(parseOptionalDecimal(m.get("maxKcal")));
                    t.setForbiddenIngredients(m.getOrDefault("forbiddenIngredients", ""));
                    t.setMaxCost(parseOptionalDecimal(m.get("maxCost")));
                    t.setNeedNutritionistConfirm(parseBool(m.getOrDefault("needNutritionistConfirm", "")) ? 1 : 0);
                    t.setRemark(m.getOrDefault("remark", ""));
                    t.setMinProtein(parseOptionalDecimal(m.get("minProtein")));
                    t.setMaxProtein(parseOptionalDecimal(m.get("maxProtein")));
                    t.setMinFat(parseOptionalDecimal(m.get("minFat")));
                    t.setMaxFat(parseOptionalDecimal(m.get("maxFat")));
                    t.setMinCarb(parseOptionalDecimal(m.get("minCarb")));
                    t.setMaxCarb(parseOptionalDecimal(m.get("maxCarb")));
                    t.setMinSodium(parseOptionalDecimal(m.get("minSodium")));
                    t.setMaxSodium(parseOptionalDecimal(m.get("maxSodium")));
                    t.setMinFiber(parseOptionalDecimal(m.get("minFiber")));
                    t.setMaxFiber(parseOptionalDecimal(m.get("maxFiber")));
                    t.setStatus(1);
                    dataService.saveTag(t);
                }
            }
            case DISH -> {
                for (Map<String, String> m : rows) {
                    Dish d = new Dish();
                    d.setDishName(m.get("dishName"));
                    d.setCategory(m.get("category"));
                    d.setIngredients(m.getOrDefault("ingredients", ""));
                    d.setTabooTags(m.getOrDefault("tabooTags", ""));
                    d.setUnitCost(parseOptionalDecimal(m.get("unitCost")));
                    d.setCapacityLimit(parseOptionalInt(m.get("capacityLimit")));
                    d.setStatus(1);
                    dataService.saveDish(d);
                }
            }
            default -> {
                for (Map<String, String> m : rows) {
                    Nutrition n = new Nutrition();
                    n.setDishId(Long.parseLong(m.get("dishId").trim()));
                    n.setKcal(parseOptionalDecimal(m.get("kcal")));
                    n.setProtein(parseOptionalDecimal(m.get("protein")));
                    n.setFat(parseOptionalDecimal(m.get("fat")));
                    n.setCarb(parseOptionalDecimal(m.get("carb")));
                    n.setSodium(parseOptionalDecimal(m.get("sodium")));
                    n.setFiber(parseOptionalDecimal(m.get("fiber")));
                    dataService.saveNutrition(n);
                }
            }
        }
    }

    // ---------------- 校验 ----------------

    private String validate(String type, Map<String, String> m, Set<String> seen) {
        try {
            switch (type) {
                case RESIDENT -> {
                    String name = m.getOrDefault("name", "");
                    String phone = normalizePhone(m.getOrDefault("phone", ""));
                    if (name.isBlank()) {
                        return "姓名不能为空";
                    }
                    if (phone.isBlank()) {
                        return "手机号不能为空";
                    }
                    if (!PHONE.matcher(phone).matches()) {
                        return "手机号格式不正确（应为11位、以1开头）：" + m.get("phone");
                    }
                    if (seen != null && !seen.add("P:" + phone)) {
                        return "手机号在本次导入中重复：" + phone;
                    }
                    if (dataService.phoneExists(phone)) {
                        return "手机号已存在：" + phone;
                    }
                    BigDecimal budget = parseOptionalDecimal(m.get("dailyBudget"));
                    if (budget != null && budget.signum() < 0) {
                        return "单餐预算不能为负数";
                    }
                    String special = m.getOrDefault("specialPopulation", "");
                    if (!special.isBlank() && !isBoolText(special)) {
                        return "是否特殊人群只能填 是/否/1/0";
                    }
                }
                case TAG -> {
                    String code = m.getOrDefault("tagCode", "");
                    String name = m.getOrDefault("tagName", "");
                    if (code.isBlank()) {
                        return "标签编码不能为空";
                    }
                    if (name.isBlank()) {
                        return "标签名称不能为空";
                    }
                    if (!TAG_CODE.matcher(code).matches()) {
                        return "标签编码只能包含字母、数字、下划线和中划线：" + code;
                    }
                    if (seen != null && !seen.add("C:" + code.toLowerCase(Locale.ROOT))) {
                        return "标签编码在本次导入中重复：" + code;
                    }
                    BigDecimal min = parseOptionalDecimal(m.get("minKcal"));
                    BigDecimal max = parseOptionalDecimal(m.get("maxKcal"));
                    if (min != null && min.signum() < 0 || max != null && max.signum() < 0) {
                        return "热量范围不能为负数";
                    }
                    if (min != null && max != null && min.compareTo(max) > 0) {
                        return "最低热量不能大于最高热量";
                    }
                    BigDecimal cost = parseOptionalDecimal(m.get("maxCost"));
                    if (cost != null && cost.signum() < 0) {
                        return "成本上限不能为负数";
                    }
                    String nutrientError = validateTagNutrients(m);
                    if (nutrientError != null) {
                        return nutrientError;
                    }
                    String need = m.getOrDefault("needNutritionistConfirm", "");
                    if (!need.isBlank() && !isBoolText(need)) {
                        return "需营养师确认只能填 是/否/1/0";
                    }
                    if (dataService.tagCodeExists(code)) {
                        return "标签编码已存在：" + code;
                    }
                }
                case DISH -> {
                    String name = m.getOrDefault("dishName", "");
                    if (name.isBlank()) {
                        return "菜品名称不能为空";
                    }
                    if (m.getOrDefault("category", "").isBlank()) {
                        return "分类不能为空";
                    }
                    if (seen != null && !seen.add("D:" + name)) {
                        return "菜品名称在本次导入中重复：" + name;
                    }
                    BigDecimal cost = parseOptionalDecimal(m.get("unitCost"));
                    if (cost != null && cost.signum() < 0) {
                        return "单份成本不能为负数";
                    }
                    Integer limit = parseOptionalInt(m.get("capacityLimit"));
                    if (limit != null && limit < 0) {
                        return "限量不能为负数";
                    }
                    if (dataService.dishNameExists(name)) {
                        return "菜品名称已存在：" + name;
                    }
                }
                default -> {
                    String dishIdText = m.getOrDefault("dishId", "").trim();
                    if (dishIdText.isBlank()) {
                        return "菜品ID不能为空";
                    }
                    long dishId;
                    try {
                        dishId = Long.parseLong(dishIdText);
                    } catch (NumberFormatException e) {
                        return "菜品ID必须为数字：" + dishIdText;
                    }
                    if (seen != null && !seen.add("N:" + dishId)) {
                        return "同一菜品的营养成分在本次导入中重复，菜品ID：" + dishId;
                    }
                    if (!dataService.dishIdExists(dishId)) {
                        return "菜品不存在，菜品ID：" + dishId;
                    }
                    String kcalText = m.getOrDefault("kcal", "");
                    if (kcalText.isBlank()) {
                        return "热量必填";
                    }
                    BigDecimal kcal = parseOptionalDecimal(kcalText);
                    if (kcal == null || kcal.signum() < 0) {
                        return "热量不能为负数";
                    }
                    for (String col : List.of("protein", "fat", "carb", "sodium", "fiber")) {
                        BigDecimal v = parseOptionalDecimal(m.get(col));
                        if (v != null && v.signum() < 0) {
                            return "营养数值不能为负数";
                        }
                    }
                }
            }
            return null;
        } catch (BizException e) {
            return e.getMessage();
        } catch (Exception e) {
            return "数据格式有误：" + e.getMessage();
        }
    }

    private String validateTagNutrients(Map<String, String> m) {
        String[][] rules = {
                {"minProtein", "maxProtein", "蛋白质"}, {"minFat", "maxFat", "脂肪"},
                {"minCarb", "maxCarb", "碳水化合物"}, {"minSodium", "maxSodium", "钠"},
                {"minFiber", "maxFiber", "膳食纤维"}
        };
        for (String[] rule : rules) {
            BigDecimal min = parseOptionalDecimal(m.get(rule[0]));
            BigDecimal max = parseOptionalDecimal(m.get(rule[1]));
            if (min != null && min.signum() < 0 || max != null && max.signum() < 0) {
                return rule[2] + "限制不能为负数";
            }
            if (min != null && max != null && min.compareTo(max) > 0) {
                return rule[2] + "下限不能大于上限";
            }
        }
        return null;
    }

    // ---------------- 工具 ----------------

    private static String clean(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\u00A0", " ").replace("\uFEFF", "").trim();
    }

    private static String normalizePhone(String s) {
        return clean(s).replaceAll("[\\s-]", "");
    }

    private static boolean isBoolText(String s) {
        String t = clean(s).toLowerCase(Locale.ROOT);
        return BOOL_TRUE.contains(t) || BOOL_FALSE.contains(t);
    }

    private static boolean parseBool(String s) {
        return BOOL_TRUE.contains(clean(s).toLowerCase(Locale.ROOT));
    }

    private static BigDecimal parseDecimal(String s, BigDecimal def) {
        BigDecimal v = parseOptionalDecimal(s);
        return v == null ? def : v;
    }

    private static BigDecimal parseOptionalDecimal(String s) {
        String t = clean(s);
        if (t.isEmpty()) {
            return null;
        }
        t = t.replace(",", "").replace("，", "").replace("元", "").replace("¥", "").replace("￥", "");
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException e) {
            throw new BizException(400, "数值格式不正确：" + s);
        }
    }

    private static Integer parseOptionalInt(String s) {
        String t = clean(s);
        if (t.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(t.replace(",", "")).intValueExact();
        } catch (Exception e) {
            throw new BizException(400, "整数格式不正确：" + s);
        }
    }

    private static String scalar(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof Double d && d == Math.rint(d) && Math.abs(d) < 9.2E15) {
            return String.valueOf(d.longValue());
        }
        if (v instanceof BigDecimal bd) {
            return bd.stripTrailingZeros().toPlainString();
        }
        return String.valueOf(v).trim();
    }
}

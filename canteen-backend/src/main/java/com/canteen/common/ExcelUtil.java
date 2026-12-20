package com.canteen.common;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.event.AnalysisEventListener;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * EasyExcel 封装：导出可指定业务表头，导入按表头名称读取每行。
 */
public final class ExcelUtil {

    private ExcelUtil() {
    }

    /** 导出 Excel；header 为每个列的业务表头，rows 为每行数据（与 header 顺序一致）。 */
    public static void write(OutputStream out, String sheetName, List<String> header, List<List<Object>> rows) {
        List<List<String>> head = new ArrayList<>();
        for (String h : header) {
            head.add(List.of(h));
        }
        EasyExcel.write(out).head(head).sheet(sheetName).doWrite(rows);
    }

    /** 输出导入模板：仅表头。 */
    public static void writeTemplate(OutputStream out, String sheetName, List<String> header) {
        write(out, sheetName, header, List.of());
    }

    /** 读取 Excel 首个工作表，回调参数为「表头名 -> 单元格值」映射。 */
    public static void read(InputStream in, BiConsumer<Map<Integer, String>, Map<Integer, String>> onRow) {
        EasyExcel.read(in, new AnalysisEventListener<Map<Integer, String>>() {
            private Map<Integer, String> head;

            @Override
            public void invokeHeadMap(Map<Integer, String> headMap, AnalysisContext context) {
                this.head = headMap;
            }

            @Override
            public void invoke(Map<Integer, String> data, AnalysisContext context) {
                onRow.accept(head, data);
            }

            @Override
            public void doAfterAllAnalysed(AnalysisContext context) {
            }
        }).sheet().headRowNumber(1).doRead();
    }
}

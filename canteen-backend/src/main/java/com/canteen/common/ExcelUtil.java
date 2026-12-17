package com.canteen.common;

import com.alibaba.excel.EasyExcel;

import java.io.OutputStream;
import java.util.List;

public final class ExcelUtil {

    private ExcelUtil() {
    }

    public static void write(OutputStream out, String sheetName, List<List<String>> rows) {
        EasyExcel.write(out).head(head(rows.size() > 0 ? rows.get(0).size() : 0))
                .sheet(sheetName)
                .doWrite(rows);
    }

    private static List<List<String>> head(int columns) {
        return java.util.stream.IntStream.range(0, columns)
                .mapToObj(i -> java.util.List.of("列" + (i + 1)))
                .toList();
    }
}

package com.dsh.itemsword;

import java.util.ArrayList;
import java.util.List;

/**
 * Lore 展示模板（items.yml 的 lore-format）
 */
public class LoreFormat {
    public String header = "&6[武器属性]";
    public List<String> lines = new ArrayList<String>();
    /** 某一行里出现的数值占位符全是 0 时，跳过这一行 */
    public boolean skipZeroLines = true;
}

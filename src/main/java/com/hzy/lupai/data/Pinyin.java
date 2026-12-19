package com.hzy.lupai.data;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 中文路名 → 拼音英文（<b>离线通用兜底</b>）。
 * <p>
 * ⚠ 为什么需要这个类：
 * {@link RoadNames#lookup} 是<b>纯查表</b>（{@code roads_en.json} 里一条条硬编码的中文 → 英文），
 * 里面<b>没有任何汉字转拼音的规则</b>。玩家在 HowToGo 里新起一个路名，那个名字必然不在表里
 * ⇒ {@code lookup} 返回 null ⇒ 一路落到 {@code fixAbbr(cn)} ⇒ 牌面英文行<b>原样照抄中文</b>。
 * 这就是「新加的路名不会自动加英文行」的根因。
 * <p>
 * 这里用一张<b>内嵌</b>的常用汉字拼音表解决它（只覆盖路名常见字，不是全字表）：
 * <ul>
 *   <li>不引第三方依赖 —— 这是离线构建，加 gradle 依赖很可能直接拉不到包；</li>
 *   <li>不做 IO —— 放进 assets 要处理资源缺失、jar 内外路径等一堆边界，常量表最稳；</li>
 *   <li><b>表外的字保留原字符</b>，绝不因为一个字不认识就整条放弃。</li>
 * </ul>
 * 用法上它<b>永远排在人工表和 roads_en.json 之后</b>（见 {@link SignContent#en}），
 * 所以已经译好的路名一个都不会变。玩家想修正某条译名，照旧写
 * {@code config/lupai/roads_en.json} 覆盖即可，那层优先级更高。
 */
public final class Pinyin {

    /**
     * 汉字 → 拼音（无音调，全小写）。
     * <p>
     * 格式：每项 = 一个汉字 + 它的拼音，用空格分隔。
     * 多音字取<b>路名里最常见的那个读音</b>：
     * 「长」用 chang（长沙/长湖，不用 zhang）、「行」用 hang（银行）、
     * 「朝」用 chao、「乐」用 le、「石」用 shi、「区」用 qu。
     */
    private static final String RAW =
            // 方位 / 中心 / 规模
            "中zhong 央yang 心xin 东dong 西xi 南nan 北bei 上shang 下xia 左zuo 右you "
                    + "内nei 外wai 前qian 后hou 新xin 旧jiu 老lao 大da 小xiao 长chang 高gao 平ping 正zheng "
                    // 自然 / 山水 / 花木
                    + "沿yan 滨bin 河he 江jiang 湖hu 海hai 山shan 水shui 天tian 地di 云yun 风feng 雨yu 雪xue "
                    + "花hua 林lin 树shu 松song 柏bai 竹zhu 梅mei 兰lan 菊ju 荷he 桂gui 桃tao 李li 杏xing "
                    + "柳liu 杨yang 槐huai 榆yu 榕rong 莲lian 蓉rong 岸an 堤di 坝ba 闸zha 畔pan 波bo "
                    // 湖南 / 长沙一带常见地名用字
                    + "湘xiang 沅yuan 澧li 资zi 潭tan 滩tan 洲zhou 岳yue 麓lu 浏liu 阳yang 望wang 城cheng "
                    + "溪xi 坪ping 塘tang 岭ling 冲chong 铺pu 窑yao 渡du 湾wan 岛dao 港gang 汉han 芙fu "
                    + "星xing 隆long 观guan 音yin 寺si 庙miao 亭ting 台tai 楼lou 阁ge 塔ta 峰feng 衡heng "
                    + "常chang 德de 益yi 怀huai 邵shao 永yong 郴chen 娄lou 底di 张zhang 家jia 界jie 吉ji "
                    + "首shou 开kai 芦lu 淞song 元yuan 祁qi 蒸zheng 晖hui 晓xiao 旭xu 暮mu 跳tiao 耒lei 陵ling 株zhu "
                    + "凤feng 凰huang 龙long 虎hu 豹bao 狮shi 象xiang 麒qi 麟lin 鹤he 鹰ying 燕yan 雁yan "
                    + "沙sha 石shi 岩yan 谷gu 洞dong 泉quan 井jing 池chi 涧jian 瀑pu 潮chao 汐xi 浪lang 涛tao "
                    // 人文 / 事业 / 机构
                    + "解jie 放fang 建jian 设she 发fa 展zhan 兴xing 旺wang 繁fan 荣rong 富fu 强qiang 盛sheng "
                    + "安an 宁ning 康kang 健jian 泰tai 顺shun 利li 通tong 达da 和he 谐xie 美mei 好hao 丽li "
                    + "秀xiu 雅ya 清qing 洁jie 明ming 亮liang 光guang 辉hui 彩cai 虹hong 霞xia 晨chen 曦xi 辰chen "
                    + "月yue 日ri 时shi 世shi 纪ji 御yu 坂ban 幸xing 福fu 政zheng 修xiu 黄huang 远yuan 穗sui "
                    + "迎ying 宾bin 车che 站zhan 民min 主zhu 园yuan 场chang 广guang 公gong 交jiao 电dian 信xin "
                    + "邮you 银yin 行hang 保bao 险xian 税shui 务wu 法fa 检jian 察cha 局ju 所suo 处chu 办ban "
                    + "工gong 厂chang 商shang 业ye 农nong 军jun 事shi 科ke 技ji 文wen 化hua 体ti 育yu 卫wei "
                    + "生sheng 学xue 校xiao 医yi 院yuan 府fu 国guo 共gong 人ren 图tu 书shu 馆guan 博bo 物wu "
                    + "展zhan 览lan 太tai 静jing 怡yi 乐le 欢huan 喜xi 悦yue 欣xin 华hua 贵gui 金jin 玉yu "
                    + "珠zhu 宝bao 支zhi 辅fu 快kuai 慢man 侧ce 旁pang 对dui 面mian 边bian 头tou 口kou 里li "
                    + "郊jiao 村cun 庄zhuang 坊fang 区qu 县xian 市shi 镇zhen 乡xiang 号hao 第di 期qi 段duan "
                    + "智zhi 慧hui 创chuang 意yi 梦meng 想xiang 飞fei 翔xiang 腾teng 运yun 航hang 途tu 起qi "
                    + "梧wu 桐tong 茶cha 香xiang 果guo 蔬shu 稻dao 麦mai 棉mian 藤teng 琴qin 棋qi 画hua "
                    + "诗shi 词ci 歌ge 舞wu 朝chao 碧bi 蓝lan 绿lv 青qing 紫zi 红hong 橙cheng 粉fen 融rong "
                    + "贸mao 易yi 庆qing 贺he 兆zhao 祥xiang 瑞rui 寿shou 春chun 夏xia 秋qiu 冬dong 初chu "
                    + "源yuan 流liu 派pai 汇hui 墙qiang 门men 窗chuang 房fang 屋wu 舍she 厦sha 苑yuan 圃pu "
                    // 序数 / 数字
                    + "一yi 二er 三san 四si 五wu 六liu 七qi 八ba 九jiu 十shi 百bai 千qian 万wan 亿yi "
                    // 经纬路网 / 互通 / 收费站 / 立交 / 街道等地名里常见的字
                    + "经jing 纬wei 互hu 收shou 费fei 速su 足zu 都du 服fu 街jie 桥qiao 立li "
                    + "津jin 架jia 刻ke 沼zhao 巷xiang 环huan 路lu 道dao 方fang 机ji 圆yuan";

    private static final Map<Character, String> HAN = new HashMap<>();
    /**
     * 全量拼音表：构建期由 pypinyin 生成的 {@code assets/lupai/pinyin.tsv}
     * （U+4E00–U+9FFF 基本汉字区 20924 字）。{@link #HAN} 里的手写条目优先，
     * 用来纠正多音字/路名习惯读法（长=chang、行=hang 等）。
     */
    private static final Map<Character, String> FULL = new HashMap<>();

    /**
     * 道路类型后缀 → 英文。
     * <p>
     * 静态块里按「中文长度降序」排过序，保证长后缀先命中：
     * 「大道」必须先于「道」、「高速公路」必须先于「高速」和「公路」。
     * 这里只写不带句点的缩写，结尾统一交给 {@link SignContent#fixAbbr} 补点（Rd → Rd.）。
     */
    private static final String[][] SUFFIX = {
            {"高速公路", "Expy"},
            {"高速", "Expy"},
            {"公路", "Hwy"},
            {"大道", "Ave"},
            {"大街", "Ave"},
            {"大路", "Rd"},
            {"胡同", "Hutong"},
            {"立交桥", "Bridge"},
            {"高架桥", "Bridge"},
            {"跨线桥", "Bridge"},
            {"天桥", "Footbridge"},
            {"大桥", "Bridge"},
            {"桥", "Bridge"},
            {"环岛", "Ring"},
            {"环线", "Ring"},
            {"环", "Ring"},
            {"辅路", "Aux. Rd"},
            {"辅道", "Aux. Rd"},
            {"支路", "Branch Rd"},
            {"广场", "Sq"},
            {"公园", "Park"},
            {"隧道", "Tunnel"},
            {"火车站", "Rail Sta."},
            {"车站", "Sta."},
            {"机场", "Airport"},
            {"开发区", "Dev. Zone"},
            {"新区", "New Dist."},
            {"港", "Port"},
            {"路", "Rd"},
            {"街", "St"},
            {"巷", "Ln"},
            {"弄", "Ln"},
            {"道", "Ave"},
    };

    static {
        for (String item : RAW.split(" ")) {
            if (item.length() < 2) continue;
            HAN.put(item.charAt(0), item.substring(1));
        }
        // 加载全量拼音表（资源缺失时静默退回只有手写表，行为不变）
        try (InputStream in = Pinyin.class.getResourceAsStream("/assets/lupai/pinyin.tsv")) {
            if (in != null) {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        int tab = line.indexOf('\t');
                        if (tab <= 0 || tab + 1 >= line.length()) continue;
                        String py = line.substring(tab + 1).trim();
                        if (!py.isEmpty()) FULL.put(line.charAt(0), py);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        // 稳定排序（TimSort）：等长的后缀保持上面的书写顺序
        Arrays.sort(SUFFIX, (a, b) -> b[0].length() - a[0].length());
    }

    private Pinyin() {
    }

    /**
     * 把一个中文路名转成「拼音 + 道路后缀英文」。
     *
     * @return 转换结果；<b>没有汉字</b>（已经是英文）或无法转换时返回 null，让调用方走原样返回
     */
    public static String convert(String cn) {
        if (cn == null) return null;
        String name = cn.trim();
        if (name.isEmpty()) return null;

        boolean anyHan = false;
        for (int i = 0; i < name.length(); i++) {
            if (isHan(name.charAt(i))) {
                anyHan = true;
                break;
            }
        }
        // 已经是纯英文/数字（如「Zhongshan Rd」）就别再加工，交给上层原样用
        if (!anyHan) return null;

        String suffixEn = null;
        for (String[] s : SUFFIX) {
            // 严格大于：剥掉后缀后必须还剩至少一个字，否则「大道」这种纯后缀名会被剥成空
            if (name.length() > s[0].length() && name.endsWith(s[0])) {
                suffixEn = s[1];
                name = name.substring(0, name.length() - s[0].length());
                break;
            }
        }

        String base = romanize(name);
        // 一个拼音都转不出来（整条都是表外生僻字）→ 让调用方回退原中文，
        // 不要只输出一个孤零零的 "Rd"/"Ave"
        if (base.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(base);
        if (suffixEn != null) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(suffixEn);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /**
     * 逐字转拼音拼成一串，<b>整串只大写第一个字母</b>（中央北 → Zhongyangbei、经一 → Jingyi），
     * 与内置 roads_en.json 和拉丁转写的惯例一致。
     * <p>
     * ⚠ 以前是每个字的拼音都大写首字母（ZhongYangBei），和内置表 "Zhongyangbei" 不一致；
     * 而且「经」不在字表里时会被原样留下，变成「经Yi Rd.」这种中英混杂 ——
     * 用户实测「经一路 → 经YI Rd.」就是这个原因。
     * <p>
     * 遇到表里没有的字直接跳过（绝不把汉字混进英文路名）。只有整条都认不出时
     * {@link #convert(String)} 才返回 null，由调用方回退原中文。
     */
    private static String romanize(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            String py = HAN.get(c);
            if (py == null) py = FULL.get(c);
            if (py != null) {
                sb.append(py);
            } else if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if (c < 128) {
                // ASCII 字母保留原样（「G1 首都高速」里的 G1），标点丢弃，空格压成一个
                if (Character.isLetter(c)) {
                    sb.append(c);
                } else if (c == ' ') {
                    if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
                }
            }
            // 其余（全角标点等）直接丢弃
        }
        // 整串只大写第一个字母（空格后的下一个词首字母也大写，处理「S101 机场」这种混写）
        String raw = sb.toString().trim();
        StringBuilder out = new StringBuilder(raw.length());
        boolean wordStart = true;
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == ' ') {
                out.append(ch);
                wordStart = true;
            } else if (wordStart && Character.isLetter(ch)) {
                out.append(Character.toUpperCase(ch));
                wordStart = false;
            } else {
                out.append(ch);
                wordStart = false;
            }
        }
        return out.toString();
    }

    private static boolean isHan(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }
}

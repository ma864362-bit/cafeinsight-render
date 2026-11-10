package kr.cafeinsight.api.order;

/** 시작 시각 포함, 종료 시각 제외. T01=00~06, T02=06~11, T03=11~14, T04=14~17, T05=17~21, T06=21~24. */
public final class TimeSlot {
    private TimeSlot() {}
    public static String codeAt(int hour) {
        if (hour < 0 || hour > 23) throw new IllegalArgumentException("Invalid hour: " + hour);
        if (hour < 6) return "T01";
        if (hour < 11) return "T02";
        if (hour < 14) return "T03";
        if (hour < 17) return "T04";
        if (hour < 21) return "T05";
        return "T06";
    }
    public static String label(String code) {
        return switch (code) {
            case "T01" -> "00~06시";
            case "T02" -> "06~11시";
            case "T03" -> "11~14시";
            case "T04" -> "14~17시";
            case "T05" -> "17~21시";
            case "T06" -> "21~24시";
            default -> throw new IllegalArgumentException("Unknown time slot: " + code);
        };
    }
}

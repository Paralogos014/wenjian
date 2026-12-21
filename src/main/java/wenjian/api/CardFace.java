package wenjian.api;

import java.util.List;

/** Public print only. Do not put a bearer token, a filename, or live access rights in these fields. */
public record CardFace(String style, String title, String name, String subtitle, String number,
                       String issuer, String portrait, List<String> front, List<String> back) {
    public CardFace {
        if (!style.matches("[a-z0-9_-]{1,24}")) throw new IllegalArgumentException("card style");
        field(title,32); field(name,32); field(subtitle,48); field(number,32); field(issuer,48);
        if (portrait.length()>128 || (!portrait.isEmpty() &&
            !portrait.matches("[a-z0-9_.-]+:textures/portraits/[a-z0-9_-]+\\.png")))
            throw new IllegalArgumentException("local card portrait");
        front=lines(front,3,48);
        back=lines(back,6,64);
    }
    private static void field(String text,int length) {
        if (text.length()>length || text.chars().anyMatch(c->Character.isISOControl(c)||c=='§'))
            throw new IllegalArgumentException("invalid card text");
    }
    private static List<String> lines(List<String> input,int count,int length) {
        if(input.size()>count) throw new IllegalArgumentException("card rows");
        input.forEach(line->field(line,length));
        return List.copyOf(input);
    }
}

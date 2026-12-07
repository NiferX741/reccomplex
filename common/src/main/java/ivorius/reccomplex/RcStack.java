package ivorius.reccomplex;

import java.util.List;

public final class RcStack {
    public final String id;
    public final int count;
    public final String name;
    public final List<String> bookPages;

    public RcStack(String id, int count, String name, List<String> bookPages) {
        this.id = id;
        this.count = count;
        this.name = name;
        this.bookPages = bookPages;
    }
}

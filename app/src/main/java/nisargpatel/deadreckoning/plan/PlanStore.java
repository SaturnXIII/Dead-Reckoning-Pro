package nisargpatel.deadreckoning.plan;

import android.content.Context;

import com.google.gson.Gson;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** Each plan is a folder: plan.json and the tile pyramid. */
public class PlanStore {
    private final File root;
    private final Gson gson = new Gson();

    public PlanStore(Context context) {
        root = new File(context.getFilesDir(), "plans");
    }

    public File dir(String id) {
        return new File(root, id.replaceAll("[^A-Za-z0-9_-]", "_"));
    }

    public File tileFile(String id, int level, int col, int row) {
        return new File(dir(id), level + "_" + col + "_" + row + ".jpg");
    }

    public void save(Plan plan) throws IOException {
        File tmp = new File(dir(plan.id), "plan.json.tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            gson.toJson(plan, w);
        }
        if (!tmp.renameTo(new File(dir(plan.id), "plan.json"))) throw new IOException("Cannot save plan");
    }

    public Plan get(String id) {
        if (id == null) return null;
        try (Reader r = new InputStreamReader(new FileInputStream(new File(dir(id), "plan.json")),
                StandardCharsets.UTF_8)) {
            Plan plan = gson.fromJson(r, Plan.class);
            if (plan != null && plan.points == null) plan.points = new ArrayList<>();
            return plan;
        } catch (Exception e) {
            return null;
        }
    }

    public void delete(String id) {
        File[] files = dir(id).listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
        dir(id).delete();
    }
}

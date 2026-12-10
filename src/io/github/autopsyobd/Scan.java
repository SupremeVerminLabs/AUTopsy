package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Everything one scan collected. A null code list means the car did not answer, not "no codes". */
public final class Scan {
    public String source = "CAR"; // or "DEMO"
    public long time;
    public Double adapterVolts;
    public Boolean can;
    public String vin;
    public List<String> stored, pending, permanent;
    public int[] status;
    public Set<Integer> supported = new TreeSet<>();
    public final Map<Integer, Double> live = new LinkedHashMap<>();
    public String freezeDtc;
    public final Map<Integer, Double> freeze = new LinkedHashMap<>();
    public final List<String> notes = new ArrayList<>();
    public final StringBuilder log = new StringBuilder();
    public boolean connected;
}

package org.mcfb.rescueroute;

import org.mcfb.rescueroute.data.DataLoader;
import org.mcfb.rescueroute.data.DataSet;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** Small synthetic exports for rule tests (clearly test-only data) plus the bundled real sample exports. */
public final class Fixtures {
    public static final LocalDate SNAP = LocalDate.of(2026, 12, 11);

    public static final String INV_HEADER = "pallet_id,item_code,item_description,category,storage,source,received_date,donation_date_on_record,sorted_on,date_on_label,est_days_left,est_basis,cases_on_hand,lbs,location,posted_to_portal,cases_on_open_orders\n";
    public static final String PARTNER_HEADER = "partner_id,label,type,zip,town,orders_placed_by,gets_food_by,usual_order_days,distribution_days,families_per_week,has_cooler,has_freezer,cold_storage_pallets,dry_storage_pallets,pantry_software,reports_monthly_by,can_take_same_day_offer\n";
    public static final String CAL_HEADER = "date,weekday,partner_id,distribution_type,zip,start_time,food_drop_time,expected_households,pallets_planned,cancelled,cancel_reason\n";
    public static final String ORD_HEADER = "order_no,partner_id,placed_at,requested_date,delivery_or_pickup,time_partner_chose,status,comment_box,lines,total_cases_ordered,approx_lbs_ordered\n";
    public static final String PICKUP_HEADER = "pickup_date,weekday,store_id,chain,store_type,store_zip,collected_by,category_as_entered,pounds,how_it_reached_mcfb,entered_in_primarius_on,days_late,note,in_meal_connect\n";

    public static String partner(String id, String gets, String cooler, String freezer, String cold, String dry, String sameDay, String zip) {
        return id + ",Partner " + id + ",Church pantry," + zip + ",Conroe,\"Partner, on the portal\"," + gets + ",Mon,Fri,100," + cooler + "," + freezer + "," + cold + "," + dry + ",Paper,Airtable form," + sameDay + "\n";
    }

    public static String event(String date, String pid, String cancelled) {
        return date + ",Fri," + pid + ",Pantry day,77301,16:00,,50,," + cancelled + ",\n";
    }

    public static DataSet build(String inv, String partners, String cal, String orders, String pickups) {
        Map<String, String> files = new HashMap<>();
        files.put(DataLoader.INVENTORY, INV_HEADER + inv);
        files.put(DataLoader.PARTNERS, PARTNER_HEADER + partners);
        files.put(DataLoader.CALENDAR, CAL_HEADER + cal);
        files.put(DataLoader.ORDERS, ORD_HEADER + (orders == null ? "" : orders));
        if (pickups != null) files.put(DataLoader.STORE_PICKUPS, PICKUP_HEADER + pickups);
        return DataLoader.load(n -> files.containsKey(n) ? new StringReader(files.get(n)) : null, SNAP, "test fixture");
    }

    public static DataSet real() {
        return DataLoader.load(n -> {
            ClassPathResource r = new ClassPathResource("sample-data/" + n);
            return r.exists() ? new InputStreamReader(r.getInputStream(), StandardCharsets.UTF_8) : null;
        }, SNAP, "bundled sample exports");
    }
}

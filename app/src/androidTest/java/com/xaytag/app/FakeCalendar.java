package com.xaytag.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import java.time.LocalDate;

/** Morgen beginnt um 6:15 etwas, übermorgen bis in fünf Tagen ist frei. Ohne Kotlin, weil der Prozess der Tests keins hat. */
public class FakeCalendar extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        MatrixCursor c = new MatrixCursor(new String[]{"day", "free", "first"});
        for (int i = 0; i < 120; i++) c.addRow(new Object[]{LocalDate.now().plusDays(i).toString(), i >= 2 && i <= 5 ? 1 : 0, i == 1 ? 375 : -1});
        return c;
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
}

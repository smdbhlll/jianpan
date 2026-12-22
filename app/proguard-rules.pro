# Room 2.6.1 creates WorkManager's database by reflection. Its consumer rule
# keeps the class name but full-mode R8 also needs the no-arg constructor.
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}

# The SWIG runtime looks up these callbacks and their parameter types by name.
-keep class org.libtorrent4j.swig.libtorrent_jni {
    static *** SwigDirector_*(...);
}
-keep class org.libtorrent4j.swig.alert_notify_callback { void on_alert(); }
-keep class org.libtorrent4j.swig.list_files_listener { boolean pred(java.lang.String); }
-keep class org.libtorrent4j.swig.set_piece_hashes_listener { void progress(int); }

# LZ4Factory loads package-private Java implementations by name, reads INSTANCE
# and calls the high-compression constructor for each compression level.
-keep,allowshrinking class net.jpountz.lz4.LZ4Factory { *; }
-keep class net.jpountz.lz4.LZ4*Java* {
    public static *** INSTANCE;
    <init>(int);
}

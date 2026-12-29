package nisargpatel.deadreckoning.activity;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.Paint;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.switchmaterial.SwitchMaterial;

import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;
import org.osmdroid.views.overlay.Polyline;
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.geo.Coordinates;
import nisargpatel.deadreckoning.geo.Geo;
import nisargpatel.deadreckoning.layer.LayerManager;
import nisargpatel.deadreckoning.layer.LayerStack;
import nisargpatel.deadreckoning.layer.LayerStore;
import nisargpatel.deadreckoning.layer.LayersSheet;
import nisargpatel.deadreckoning.layer.MapLayer;
import nisargpatel.deadreckoning.layer.TrackOverlay;
import nisargpatel.deadreckoning.model.MarkerType;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.map.ZoneActivity;
import nisargpatel.deadreckoning.model.TurnEvent;
import nisargpatel.deadreckoning.plan.Plan;
import nisargpatel.deadreckoning.plan.PlanStore;
import nisargpatel.deadreckoning.plan.PointPickerActivity;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.preferences.TurnModePreferences;
import nisargpatel.deadreckoning.sensor.DeadReckoningEngine;
import nisargpatel.deadreckoning.service.TrackingClient;
import nisargpatel.deadreckoning.service.TrackingService;
import nisargpatel.deadreckoning.storage.TripStorage;
import nisargpatel.deadreckoning.update.Updates;
import nisargpatel.deadreckoning.view.AltitudeTrack;
import nisargpatel.deadreckoning.view.DegreeDialView;
import nisargpatel.deadreckoning.view.ElevationProfileView;
import nisargpatel.deadreckoning.view.MapFit;
import nisargpatel.deadreckoning.view.TrackLines;
import nisargpatel.deadreckoning.view.TripText;

/** Displays the recording held by {@link TrackingService} and sends it the user's commands. */
public class MapFragment extends Fragment implements TrackingService.Listener, LayersSheet.Host {


    private TrackingClient client;
    private AppSettings settings;
    private TurnModePreferences turnMode;

    private MapView map;
    private MyLocationNewOverlay myLocation;
    private TrackLines trackLines;
    private Polyline returnLine;
    private Polygon uncertainty;
    private Marker positionMarker;
    private Drawable measuredIcon, estimatedIcon;
    private LayerStore layerStore;
    private LayerManager layers;
    private Marker startMarker;
    private UserMarkers userMarkers;

    private TextView textSteps, textDistance, textDuration, textAttribution, textTurn;
    private TextView textStatus, textStatusInfo, textReturn, textReturnInfo;
    private MaterialButton buttonPause;
    private FloatingActionButton fabCenter, fabReturn;
    private View fabMore;
    private View buttonStart, panel, cardTurn, cardReturn, manualControls, dialOverlay;
    private ImageView imageStatus, imageReturn, imageExpand;
    private DegreeDialView dial;
    private ElevationProfileView profile;

    private boolean follow = true;
    private boolean showReturn;
    private boolean addingMarker;
    private boolean startAfterPermissions;
    private boolean offeredResume;
    private boolean wasHandling;
    private int drawnPoints = -1;
    private int shownTurns;
    private String drawnTripId = "";
    private long lastRedraw;
    private String zoomedTripId = "";
    /** The last trip written to the disk; its track goes when the trip is deleted. */
    private String savedTripId = "";
    private boolean profileOpen;
    /** Start point chosen by the user for a recording without GPS. */
    private GeoPoint chosenStart;

    private final ActivityResultLauncher<String[]> permissionRequest = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), this::onPermissions);

    /** A point read on the map instead of typed: it goes back into the coordinates dialog. */
    private final ActivityResultLauncher<Intent> pointPicker = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                showCoordinatesDialog(new double[]{
                        result.getData().getDoubleExtra(PointPickerActivity.LAT, 0),
                        result.getData().getDoubleExtra(PointPickerActivity.LON, 0)});
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_map, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle state) {
        super.onViewCreated(v, state);
        settings = new AppSettings(requireContext());
        turnMode = new TurnModePreferences(requireContext());
        client = new TrackingClient(requireContext(), this);
        drawnPoints = -1;
        drawnTripId = "";

        textSteps = v.findViewById(R.id.textSteps);
        textDistance = v.findViewById(R.id.textDistance);
        textDuration = v.findViewById(R.id.textDuration);
        textStatus = v.findViewById(R.id.textStatus);
        textStatusInfo = v.findViewById(R.id.textStatusInfo);
        imageStatus = v.findViewById(R.id.imageStatus);
        textTurn = v.findViewById(R.id.textTurnIndicator);
        cardReturn = v.findViewById(R.id.cardReturn);
        textReturn = v.findViewById(R.id.textReturn);
        textReturnInfo = v.findViewById(R.id.textReturnInfo);
        imageReturn = v.findViewById(R.id.imageReturn);
        textAttribution = v.findViewById(R.id.textAttribution);
        buttonPause = v.findViewById(R.id.buttonPause);
        buttonStart = v.findViewById(R.id.buttonStart);
        panel = v.findViewById(R.id.panel);
        cardTurn = v.findViewById(R.id.cardTurn);
        manualControls = v.findViewById(R.id.manualTurnControls);
        dialOverlay = v.findViewById(R.id.dialOverlayContainer);
        dial = v.findViewById(R.id.degreeDialView);
        profile = v.findViewById(R.id.elevationProfile);
        imageExpand = v.findViewById(R.id.imageExpand);

        buttonStart.setOnClickListener(b -> requestStart());
        v.findViewById(R.id.buttonFinish).setOnClickListener(b -> stop());
        buttonPause.setOnClickListener(b -> {
            TrackingService s = client.get();
            if (s != null) s.setPaused(!s.isPaused());
        });
        v.findViewById(R.id.cardStatus).setOnClickListener(b -> showPositionSheet());
        v.findViewById(R.id.panelNumbers).setOnClickListener(b -> {
            profileOpen = !profileOpen;
            showProfile();
        });
        v.findViewById(R.id.buttonTurnLeft).setOnClickListener(b -> turn(-90, R.string.ind_left));
        v.findViewById(R.id.buttonTurnRight).setOnClickListener(b -> turn(90, R.string.ind_right));
        v.findViewById(R.id.buttonTurnAround).setOnClickListener(b -> turn(180, R.string.ind_uturn));
        v.findViewById(R.id.buttonOpenDial).setOnClickListener(b -> openDial());
        dialOverlay.setOnClickListener(b -> dialOverlay.setVisibility(View.GONE));
        v.findViewById(R.id.buttonConfirmDial).setOnClickListener(b -> {
            if (client.get() != null) client.get().setHeading(dial.getDegree());
            dialOverlay.setVisibility(View.GONE);
        });
        fabCenter = v.findViewById(R.id.fabCenterGPS);
        fabCenter.setOnClickListener(b -> center());
        fabReturn = v.findViewById(R.id.fabReturn);
        fabReturn.setOnClickListener(b -> {
            showReturn = !showReturn;
            onTrackingChanged();
        });
        v.findViewById(R.id.fabLayers).setOnClickListener(b ->
                new LayersSheet().show(getChildFragmentManager(), "layers"));
        fabMore = v.findViewById(R.id.fabMore);
        fabMore.setOnClickListener(this::showMore);

        initMap(v.findViewById(R.id.mapView));
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initMap(MapView view) {
        map = view;
        layerStore = new LayerStore(requireContext());
        layers = new LayerManager(map);
        map.getController().setZoom(18.0);
        Location last = lastKnownLocation();
        if (last != null) {
            map.getController().setCenter(new GeoPoint(last));
        } else {
            map.getController().setZoom(5.0);
            map.getController().setCenter(new GeoPoint(46.5, 2.5));
        }

        RotationGestureOverlay rotation = new RotationGestureOverlay(map);
        rotation.setEnabled(true);
        map.getOverlays().add(rotation);

        returnLine = line("#43A047", 8f);
        TrackOverlay trackLayer = new TrackOverlay(); // placed by the stack of layers
        trackLines = new TrackLines(map, trackLayer);
        layers.setTrack(trackLayer);

        uncertainty = new Polygon(map);
        uncertainty.getFillPaint().setColor(Color.argb(40, 255, 87, 34));
        uncertainty.getOutlinePaint().setColor(Color.argb(150, 255, 87, 34));
        uncertainty.getOutlinePaint().setStrokeWidth(2f);
        uncertainty.setOnClickListener((p, m, pos) -> false);
        uncertainty.setEnabled(false);
        map.getOverlays().add(uncertainty);

        positionMarker = new Marker(map);
        measuredIcon = ContextCompat.getDrawable(requireContext(), R.drawable.ic_here_measured);
        estimatedIcon = ContextCompat.getDrawable(requireContext(), R.drawable.ic_here_estimated);
        positionMarker.setFlat(true); // its arrow turns with the map
        positionMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
        positionMarker.setEnabled(false);
        map.getOverlays().add(positionMarker);

        startMarker = new Marker(map);
        startMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
        startMarker.setIcon(UserMarkers.icon(requireContext(), MarkerType.POINT));
        startMarker.setTitle(getString(R.string.here_title));
        startMarker.setEnabled(false);
        map.getOverlays().add(startMarker);

        map.getOverlays().add(0, new MapEventsOverlay(new MapEventsReceiver() {
            @Override
            public boolean singleTapConfirmedHelper(GeoPoint p) {
                if (!addingMarker) return false;
                userMarkers.add(p, () -> addingMarker = false);
                return true;
            }

            @Override
            public boolean longPressHelper(GeoPoint p) {
                showHereDialog(p);
                return true;
            }
        }));

        map.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE && follow) {
                follow = false;
                fabCenter.setVisibility(View.VISIBLE);
            }
            return false;
        });
        userMarkers = new UserMarkers(map);
    }

    private Polyline line(String color, float width) {
        Polyline p = new Polyline(map);
        p.getOutlinePaint().setColor(Color.parseColor(color));
        p.getOutlinePaint().setStrokeWidth(width);
        p.getOutlinePaint().setStrokeCap(Paint.Cap.ROUND);
        p.setInfoWindow(null);
        map.getOverlays().add(p);
        return p;
    }

    // ---- recording -------------------------------------------------------------------------

    private void requestStart() {
        if (Permissions.missingForRecording(requireContext()).isEmpty()) start();
        else explainPermissions(true);
    }

    /** Says why, then lets Android ask. */
    private void explainPermissions(boolean thenStart) {
        startAfterPermissions = thenStart;
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.permissions_required)
                .setMessage(R.string.permission_rationale)
                .setPositiveButton(R.string.grant, (d, w) -> permissionRequest.launch(
                        Permissions.missingForRecording(requireContext()).toArray(new String[0])))
                .setNegativeButton(R.string.later, (d, w) -> {
                    if (thenStart) start();
                })
                .show();
    }

    private void onPermissions(Map<String, Boolean> result) {
        if (getView() == null) return;
        enableMyLocation();
        boolean start = startAfterPermissions;
        startAfterPermissions = false;
        if (Permissions.lacksImportant(requireContext()) && Permissions.isBlocked(requireActivity())) {
            // Android did not ask (any more), so without this nothing would seem to happen.
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.permissions_required)
                    .setMessage(R.string.permission_blocked)
                    .setPositiveButton(R.string.open_settings, (d, w) -> Permissions.openSystemSettings(requireContext()))
                    .setNegativeButton(start ? R.string.start_anyway : R.string.later, (d, w) -> {
                        if (start) start();
                    })
                    .show();
        } else if (start) {
            // Recording without location works too (steps and compass only).
            getView().post(this::start);
        }
    }

    private void start() {
        if (client.get() == null) return;
        double lat = Double.NaN, lon = Double.NaN;
        if (chosenStart != null || settings.isNoGps() || !Permissions.hasLocation(requireContext())) {
            GeoPoint p = chosenStart;
            if (p == null) {
                Location last = lastKnownLocation();
                if (last != null) p = new GeoPoint(last);
            }
            if (p == null) {
                p = new GeoPoint(map.getMapCenter().getLatitude(), map.getMapCenter().getLongitude());
                toast(R.string.toast_no_fix);
            }
            lat = p.getLatitude();
            lon = p.getLongitude();
        }
        follow = true;
        shownTurns = 0;
        client.start(lat, lon);
        setChosenStart(null);
        toast(R.string.toast_started);
    }

    private void setChosenStart(GeoPoint p) {
        chosenStart = p;
        startMarker.setEnabled(p != null);
        if (p != null) startMarker.setPosition(p);
        map.invalidate();
    }

    /** Android closed the app during a recording: offer to go on with it. */
    private void offerResume() {
        String id = settings.getActiveTrip();
        if (offeredResume || id == null || client.get() == null || client.isRecording()) return;
        offeredResume = true;
        android.content.Context context = requireContext().getApplicationContext();
        TripStorage.IO.execute(() -> {
            Trip trip = new TripStorage(context).getTrip(id);
            post(() -> {
                if (client.isRecording()) return;
                if (trip == null) { // closed before the first autosave
                    settings.setActiveTrip(null);
                    return;
                }
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.resume_title)
                        .setMessage(getString(R.string.resume_message, trip.getTotalSteps(), trip.getTotalDistance()))
                        .setPositiveButton(R.string.resume, (d, w) -> {
                            follow = true;
                            shownTurns = trip.getTurnEvents().size();
                            client.resume(trip);
                        })
                        .setNegativeButton(R.string.resume_keep, (d, w) -> settings.setActiveTrip(null))
                        .setCancelable(false)
                        .show();
            });
        });
    }

    private void stop() {
        TrackingService s = client.get();
        if (s != null) s.stopRecording();
    }

    @Override
    public void onTripSaved(IOException error) {
        if (!isAdded()) return;
        if (error == null) {
            TrackingService s = client.get();
            if (s == null || s.getEngine() == null) return;
            savedTripId = s.getEngine().getTrip().getId();
            if (isResumed()) startActivity(TripActivity.intent(requireContext(), savedTripId, true));
            else toast(R.string.toast_saved);
        } else {
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.save_failed)
                    .setMessage(error.getLocalizedMessage())
                    .setPositiveButton(R.string.okay, null)
                    .show();
        }
    }

    private void turn(double degrees, int label) {
        if (!client.isRecording()) return;
        client.get().turn(degrees);
        showIndicator(getString(label));
    }

    /** GPS and turns, which are rarely changed on the way. */
    private void showPositionSheet() {
        BottomSheetDialog sheet = new BottomSheetDialog(requireContext());
        sheet.setContentView(R.layout.sheet_position);
        SwitchMaterial gps = sheet.findViewById(R.id.switchGps);
        SwitchMaterial compass = sheet.findViewById(R.id.switchCompass);
        View direction = sheet.findViewById(R.id.buttonDirection);
        View coordinates = sheet.findViewById(R.id.buttonCoordinates);
        if (gps == null || compass == null || direction == null || coordinates == null) return;
        coordinates.setOnClickListener(b -> {
            sheet.dismiss();
            showCoordinatesDialog();
        });
        gps.setChecked(!settings.isNoGps() && Permissions.hasLocation(requireContext()));
        gps.setOnCheckedChangeListener((b, on) -> {
            setNoGps(!on);
            if (on && !Permissions.hasLocation(requireContext())) {
                sheet.dismiss();
                explainPermissions(false);
            }
        });
        compass.setChecked(turnMode.getTurnMode() == TurnModePreferences.TurnMode.AUTO);
        compass.setOnCheckedChangeListener((b, on) -> {
            turnMode.toggleTurnMode();
            if (client.get() != null) client.get().setCompassFollow(on);
            onTrackingChanged();
        });
        direction.setVisibility(client.isRecording() ? View.VISIBLE : View.GONE);
        direction.setOnClickListener(b -> {
            sheet.dismiss();
            openDial();
        });
        sheet.show();
    }

    private void setNoGps(boolean off) {
        if (client.get() != null) client.get().setNoGps(off);
        else settings.setNoGps(off);
        onTrackingChanged();
        if (off) disableMyLocation();
        else enableMyLocation();
    }

    private void openDial() {
        if (!client.isRecording()) return;
        dial.setDegree((float) client.get().getEngine().getHeading());
        dialOverlay.setVisibility(View.VISIBLE);
    }

    // ---- display ---------------------------------------------------------------------------

    @Override
    public void onTrackingChanged() {
        if (getView() == null || client == null) return;
        TrackingService s = client.get();
        boolean recording = client.isRecording();
        boolean paused = recording && s.isPaused();
        boolean manual = turnMode.getTurnMode() == TurnModePreferences.TurnMode.MANUAL;
        DeadReckoningEngine engine = s == null ? null : s.getEngine();

        buttonStart.setVisibility(recording ? View.GONE : View.VISIBLE);
        panel.setVisibility(recording ? View.VISIBLE : View.GONE);
        buttonPause.setText(paused ? R.string.resume : R.string.pause);
        buttonPause.setIconResource(paused ? R.drawable.ic_play : R.drawable.ic_pause);
        manualControls.setVisibility(recording && manual ? View.VISIBLE : View.GONE);
        fabReturn.setVisibility(recording ? View.VISIBLE : View.GONE);
        fabReturn.setBackgroundTintList(ColorStateList.valueOf(color(showReturn ? R.color.colorReturn : R.color.cardBackground)));
        fabReturn.setImageTintList(ColorStateList.valueOf(color(showReturn ? R.color.white : R.color.colorPrimary)));
        fabCenter.setVisibility(recording && follow ? View.GONE : View.VISIBLE);
        setStatus(recording, paused, engine, s);
        map.setKeepScreenOn(recording && settings.isKeepingScreenOn());
        if (s != null) offerResume();

        if (!recording) showProfile();

        if (engine == null) return;
        textSteps.setText(TripText.count(requireContext(), engine.getStepCount()));
        textDistance.setText(TripText.distance(requireContext(), engine.getDistance()));
        if (recording) textDuration.setText(TripText.duration(engine.getDuration(android.os.SystemClock.elapsedRealtime())));
        if (recording && follow && settings.isRotatingMap()) map.setMapOrientation((float) -engine.getHeading());

        boolean handling = s.isHandlingPhone();
        if (handling != wasHandling) {
            showIndicator(getString(handling ? R.string.ind_phone_moved : R.string.ind_phone_settled));
            wasHandling = handling;
        }
        List<TurnEvent> turns = engine.getTrip().getTurnEvents();
        if (turns.size() > shownTurns) {
            showIndicator(getString(turnText(turns.get(turns.size() - 1).getTypeEnum())));
            shownTurns = turns.size();
        }
        drawTrack(engine);
        drawPosition(recording, engine);
    }

    /** Says in words how the position is known, and how well. */
    private void setStatus(boolean recording, boolean paused, DeadReckoningEngine engine, TrackingService s) {
        boolean allowed = Permissions.hasLocation(requireContext());
        boolean noGps = settings.isNoGps() || !allowed;
        int title, icon = R.drawable.ic_gps, colour = R.color.colorPrimary;
        String info;
        if (!recording) {
            title = noGps ? R.string.btn_no_gps : R.string.toast_gps_mode;
            info = getString(!allowed ? R.string.status_not_allowed : !noGps ? R.string.status_tap
                    : turnMode.getTurnMode() == TurnModePreferences.TurnMode.MANUAL ? R.string.status_no_gps_manual : R.string.status_no_gps_info);
            if (noGps) icon = R.drawable.ic_directions_walk;
        } else {
            boolean estimating = engine.isEstimating();
            double accuracy = !estimating && s.getLastLocation() != null
                    ? s.getLastLocation().getAccuracy() : engine.getUncertainty();
            title = noGps ? R.string.btn_no_gps : !estimating ? R.string.status_gps_good
                    : s.getLastLocation() == null ? R.string.searching_gps : R.string.status_gps_lost;
            info = engine.hasOrigin() ? getString(R.string.status_accuracy, accuracy, engine.getHeading())
                    : getString(R.string.status_no_position);
            if (estimating) {
                icon = R.drawable.ic_directions_walk;
                colour = R.color.colorAccent;
            }
            if (paused) {
                title = R.string.status_paused;
                icon = R.drawable.ic_pause;
                colour = R.color.textSecondary;
            }
        }
        textStatus.setText(title);
        textStatusInfo.setText(info);
        imageStatus.setImageResource(icon);
        imageStatus.setImageTintList(ColorStateList.valueOf(color(colour)));
    }

    private void drawTrack(DeadReckoningEngine engine) {
        List<GeoPoint> points = engine.getTrip().getPathPoints();
        String id = engine.getTrip().getId();
        long now = android.os.SystemClock.uptimeMillis();
        if (id.equals(drawnTripId)) {
            if (points.size() == drawnPoints) return;
            // At most once a second on long tracks, without forgetting the last points.
            long wait = points.size() < 500 ? 0 : lastRedraw + 1000 - now;
            if (wait > 0) {
                map.removeCallbacks(redraw);
                map.postDelayed(redraw, wait);
                return;
            }
        }
        drawnTripId = id;
        drawnPoints = points.size();
        lastRedraw = now;
        trackLines.show(engine.getTrip(), settings.isTrackColouredByHeight());
        showProfile();
        map.invalidate();
    }

    /** The heights walked, under the numbers when the user opens them. */
    private void showProfile() {
        TrackingService s = client.get();
        List<GeoPoint> points = client.isRecording() ? s.getEngine().getTrip().getPathPoints() : null;
        boolean available = AltitudeTrack.hasAltitudeVariation(points);
        imageExpand.setVisibility(available ? View.VISIBLE : View.GONE);
        imageExpand.setRotation(profileOpen ? 180 : 0);
        boolean open = available && profileOpen;
        if (open) profile.setPoints(points);
        else profile.clear();
        // On a short screen the buttons would climb over the GPS status.
        boolean crowded = open && getResources().getConfiguration().screenHeightDp < 600;
        fabMore.setVisibility(crowded ? View.GONE : View.VISIBLE);
    }

    private void clearTrack() {
        trackLines.clear();
        profile.clear();
        drawnTripId = "";
        drawnPoints = -1;
        map.invalidate();
    }

    private final Runnable redraw = this::onTrackingChanged;

    private void drawPosition(boolean recording, DeadReckoningEngine engine) {
        double[] p = engine.getPosition();
        boolean known = recording && p != null;
        boolean estimating = known && engine.isEstimating();
        positionMarker.setEnabled(known);
        uncertainty.setEnabled(estimating);
        returnLine.setEnabled(false);
        cardReturn.setVisibility(known && showReturn && !engine.getTrip().getPathPoints().isEmpty() ? View.VISIBLE : View.GONE);
        if (myLocation != null) myLocation.setEnabled(!known); // one dot is enough
        if (!known) return;

        GeoPoint here = new GeoPoint(p[0], p[1]);
        positionMarker.setPosition(here);
        positionMarker.setRotation((float) -engine.getHeading());
        positionMarker.setIcon(estimating ? estimatedIcon : measuredIcon);
        positionMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
        positionMarker.setTitle(getString(estimating ? R.string.estimated_position : R.string.current_position));
        if (estimating) uncertainty.setPoints(Polygon.pointsAsCircle(here, engine.getUncertainty()));
        List<GeoPoint> points = engine.getTrip().getPathPoints();
        if (showReturn && !points.isEmpty()) {
            GeoPoint start = points.get(0);
            double distance = Geo.distance(p[0], p[1], start.getLatitude(), start.getLongitude());
            double bearing = Geo.bearing(p[0], p[1], start.getLatitude(), start.getLongitude());
            List<GeoPoint> back = new ArrayList<>();
            back.add(here);
            back.add(start);
            returnLine.setPoints(back);
            returnLine.setEnabled(true);
            // Relative to the walking direction, so it can be followed without reading the map.
            double side = Geo.angleDiff(bearing, engine.getHeading());
            boolean near = distance < Math.max(8, estimating ? engine.getUncertainty() : 0);
            textReturn.setText(getString(R.string.return_distance, TripText.distance(requireContext(), distance)));
            textReturnInfo.setText(near ? R.string.return_near : sideText(side));
            imageReturn.setRotation((float) side);
            imageReturn.setAlpha(near ? 0.3f : 1f);
        }
        if (follow) {
            String id = engine.getTrip().getId();
            if (!id.equals(zoomedTripId)) { // the map may still show the whole country
                zoomedTripId = id;
                if (map.getZoomLevelDouble() < 15) map.getController().setZoom(18.0);
            }
            map.getController().setCenter(here);
        }
        map.invalidate();
    }

    private static int sideText(double side) {
        double a = Math.abs(side);
        if (a < 20) return R.string.return_ahead;
        if (a > 150) return R.string.return_behind;
        if (a > 110) return side > 0 ? R.string.return_behind_right : R.string.return_behind_left;
        if (a < 60) return side > 0 ? R.string.return_slightly_right : R.string.return_slightly_left;
        return side > 0 ? R.string.return_right : R.string.return_left;
    }

    private static int turnText(TurnEvent.TurnType type) {
        switch (type) {
            case LEFT: return R.string.ind_left;
            case RIGHT: return R.string.ind_right;
            case SLIGHT_LEFT: return R.string.return_slightly_left;
            case SLIGHT_RIGHT: return R.string.return_slightly_right;
            default: return R.string.ind_uturn;
        }
    }

    private void showIndicator(String text) {
        textTurn.setText(text);
        cardTurn.setVisibility(View.VISIBLE);
        cardTurn.removeCallbacks(hideIndicator);
        cardTurn.postDelayed(hideIndicator, 2000);
    }

    private final Runnable hideIndicator = () -> cardTurn.setVisibility(View.GONE);

    private void center() {
        follow = true;
        fabCenter.setVisibility(client.isRecording() ? View.GONE : View.VISIBLE);
        DeadReckoningEngine engine = client.get() == null ? null : client.get().getEngine();
        double[] p = client.isRecording() && engine != null ? engine.getPosition() : null;
        Location last = p == null ? lastKnownLocation() : null;
        if (p != null) {
            map.getController().animateTo(new GeoPoint(p[0], p[1]));
        } else if (last != null) {
            map.getController().animateTo(new GeoPoint(last));
            map.getController().setZoom(19.0);
        } else {
            toast(R.string.searching_gps);
        }
    }

    // ---- location dot ------------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private Location lastKnownLocation() {
        if (!Permissions.hasLocation(requireContext())) return null;
        if (myLocation != null && myLocation.getLastFix() != null && !settings.isNoGps()) {
            return myLocation.getLastFix();
        }
        LocationManager lm = (LocationManager) requireContext().getSystemService(android.content.Context.LOCATION_SERVICE);
        // "No GPS" means no new fix is requested; a position already known is only a start hint.
        Location best = null;
        for (String provider : lm.getProviders(true)) {
            Location l = lm.getLastKnownLocation(provider);
            if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
        }
        return best;
    }

    private void enableMyLocation() {
        if (map == null || settings.isNoGps() || !Permissions.hasLocation(requireContext())) return;
        if (myLocation == null) {
            myLocation = new MyLocationNewOverlay(new GpsMyLocationProvider(requireContext()), map);
            map.getOverlays().add(myLocation);
        }
        myLocation.enableMyLocation();
    }

    private void disableMyLocation() {
        if (myLocation == null) return;
        myLocation.disableMyLocation();
        map.getOverlays().remove(myLocation);
        myLocation = null;
        map.invalidate();
    }

    // ---- "I am here", markers, layers --------------------------------------------------------

    /** A long press on the map: its coordinates, to be copied or walked from. */
    private void showHereDialog(GeoPoint p) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.here_title)
                .setMessage(client.isRecording() ? R.string.here_correct : R.string.here_start)
                .setView(PlaceView.of(requireContext(), p.getLatitude(), p.getLongitude()))
                .setPositiveButton(R.string.confirm, (d, w) -> placeAt(p))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showCoordinatesDialog() {
        showCoordinatesDialog(null);
    }

    /** Without GPS, a position read on a map, chosen on it or given by someone else. */
    private void showCoordinatesDialog(double[] chosen) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_coordinates, null);
        EditText input = view.findViewById(R.id.editCoordinates);
        double[] known = chosen != null ? chosen : knownPosition();
        if (known != null) input.setText(Coordinates.format(known[0], known[1]));
        boolean recording = client.isRecording();
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.coord_title)
                .setMessage(getString(R.string.coord_formats) + "\n"
                        + getString(recording ? R.string.coord_correct : R.string.coord_start))
                .setView(view)
                .setPositiveButton(R.string.confirm, null) // kept open while the text is not understood
                .setNegativeButton(R.string.cancel, null)
                .create();
        view.findViewById(R.id.buttonPickOnMap).setOnClickListener(b -> {
            dialog.dismiss();
            pickOnMap(String.valueOf(input.getText()));
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            double[] p = Coordinates.parse(String.valueOf(input.getText()));
            if (p == null) {
                toast(R.string.coord_bad);
                return;
            }
            placeAt(new GeoPoint(p[0], p[1]));
            dialog.dismiss();
        });
    }

    /** The map opens under a cross, on the point already known or on what is being looked at. */
    private void pickOnMap(String typed) {
        double[] p = Coordinates.parse(typed);
        if (p == null) p = knownPosition();
        if (p == null) p = new double[]{map.getMapCenter().getLatitude(), map.getMapCenter().getLongitude()};
        pointPicker.launch(new Intent(requireContext(), PointPickerActivity.class)
                .putExtra(PointPickerActivity.LAT, p[0])
                .putExtra(PointPickerActivity.LON, p[1])
                .putExtra(PointPickerActivity.TITLE, R.string.coord_pick)
                .putExtra(PointPickerActivity.HINT, R.string.coord_pick_hint));
    }

    /** The position of the recording, or the last one the phone knows. */
    private double[] knownPosition() {
        DeadReckoningEngine engine = client.get() == null ? null : client.get().getEngine();
        double[] p = client.isRecording() && engine != null ? engine.getPosition() : null;
        if (p != null) return p;
        Location last = lastKnownLocation();
        return last == null ? null : new double[]{last.getLatitude(), last.getLongitude()};
    }

    /** Start point of the next recording, or correction of the one running. */
    private void placeAt(GeoPoint p) {
        if (client.isRecording()) client.get().setPosition(p.getLatitude(), p.getLongitude());
        else setChosenStart(p);
        map.getController().animateTo(p);
        toast(R.string.coord_set);
    }

    @Override
    public void onLayersChanged(LayerStack stack) {
        for (MapLayer layer : stack.layers) {
            if (layer.visible) ensurePlaced(layer);
        }
        layers.apply(stack);
        textAttribution.setText(layers.getAttribution());
        textAttribution.setVisibility(layers.getAttribution().isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onOpacityChanged(MapLayer layer) {
        layers.setOpacity(layer);
    }

    @Override
    public void downloadZone() {
        startActivity(new Intent(requireContext(), ZoneActivity.class)
                .putExtra(ZoneActivity.LAT, map.getMapCenter().getLatitude())
                .putExtra(ZoneActivity.LON, map.getMapCenter().getLongitude())
                .putExtra(ZoneActivity.ZOOM, map.getZoomLevelDouble()));
    }

    @Override
    public void showLayer(MapLayer layer) {
        // A map that was just laid out has no size yet.
        map.post(() -> {
            if (getView() == null) return;
            BoundingBox area = layers.bounds(layer);
            if (area == null) return;
            follow = false;
            fabCenter.setVisibility(View.VISIBLE);
            map.setMapOrientation(0);
            MapFit.show(map, area, 20);
        });
    }

    /**
     * An image with a scale but no coordinates can still be the map: it gets a provisional place,
     * where the user is thought to be. "I am here" then tells where on it a recording starts.
     */
    private void ensurePlaced(MapLayer layer) {
        if (layer.type != MapLayer.Type.IMAGE) return;
        PlanStore plans = new PlanStore(requireContext());
        Plan plan = plans.get(layer.ref);
        if (plan == null || !plan.hasScale() || plan.isPlaced()) return;
        TrackingService s = client.get();
        double[] here = client.isRecording() ? s.getEngine().getPosition() : null;
        Location last = here == null ? lastKnownLocation() : null;
        if (here != null) plan.placeRoughly(here[0], here[1]);
        else if (last != null) plan.placeRoughly(last.getLatitude(), last.getLongitude());
        else plan.placeRoughly(map.getMapCenter().getLatitude(), map.getMapCenter().getLongitude());
        try {
            plans.save(plan);
        } catch (IOException e) {
            Toast.makeText(requireContext(), getString(R.string.error, e.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    private void showMore(View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        menu.getMenu().add(R.string.add_marker).setOnMenuItemClickListener(i -> {
            addingMarker = true;
            toast(R.string.tap_location);
            return true;
        });
        menu.getMenu().add(R.string.clear_all).setOnMenuItemClickListener(i -> {
            showClearDialog();
            return true;
        });
        menu.show();
    }

    private void showClearDialog() {
        String[] options = {getString(R.string.clear_tracks_only), getString(R.string.clear_markers_only),
                getString(R.string.clear_everything)};
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.clear_confirmation)
                .setItems(options, (d, which) -> {
                    if (which != 1) {
                        if (client.isRecording()) {
                            toast(R.string.stop_first);
                        } else {
                            if (client.get() != null) client.get().forgetTrip();
                            clearTrack();
                        }
                    }
                    if (which != 0) {
                        userMarkers.clear();
                    }
                    map.invalidate();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---- lifecycle ---------------------------------------------------------------------------

    @Override
    public void onStart() {
        super.onStart();
        client.connect();
        if (!settings.wasGuideShown()) {
            settings.setGuideShown();
            startActivity(new Intent(requireContext(), GuideActivity.class).putExtra(GuideActivity.FIRST, true));
            return; // the permissions are explained when coming back
        }
        if (!settings.werePermissionsAsked()) {
            settings.setPermissionsAsked();
            if (!Permissions.missingForRecording(requireContext()).isEmpty()) explainPermissions(false);
            return;
        }
        if (settings.getActiveTrip() == null) Updates.checkDaily(settings, updateListener);
    }

    private final Updates.Listener updateListener = new Updates.Listener() {
        @Override
        public void onChecked(String tag) {
            // Never in the way of a recording, or of the offer to resume one.
            if (tag == null || !isResumed() || isHidden() || settings.getActiveTrip() != null) return;
            if (Updates.shouldPropose(settings, tag)) Updates.propose(requireContext(), tag);
        }

        @Override
        public void onFailed() {} // tried again tomorrow
    };

    @Override
    public void onResume() {
        super.onResume();
        map.onResume();
        if (settings.isNoGps()) disableMyLocation();
        else enableMyLocation();
        LayerStack stack = layerStore.load();
        onLayersChanged(stack);
        MapLayer focus = stack.get(layerStore.takeFocus());
        if (focus != null) showLayer(focus);
        if (!settings.isRotatingMap() && client.isRecording()) map.setMapOrientation(0);
        drawnPoints = -1;
        onTrackingChanged();
        clearIfDeleted();
    }

    /** The trip on the map may have been deleted on another screen. */
    private void clearIfDeleted() {
        String id = savedTripId;
        if (id.isEmpty() || !id.equals(drawnTripId) || client.isRecording()) return;
        TripStorage storage = new TripStorage(requireContext());
        TripStorage.IO.execute(() -> {
            if (!storage.exists(id)) post(() -> {
                if (!id.equals(drawnTripId) || client.isRecording()) return;
                if (client.get() != null) client.get().forgetTrip();
                clearTrack();
            });
        });
    }

    @Override
    public void onPause() {
        super.onPause();
        map.onPause();
        if (myLocation != null) myLocation.disableMyLocation();
    }

    @Override
    public void onStop() {
        super.onStop();
        client.disconnect(); // the recording goes on in the service
    }

    @Override
    public void onDestroyView() {
        cardTurn.removeCallbacks(hideIndicator);
        map.removeCallbacks(redraw);
        myLocation = null;
        layers.clear();
        map.onDetach();
        super.onDestroyView();
    }

    private void post(Runnable r) {
        View v = getView();
        if (v != null) {
            v.post(() -> {
                if (getView() != null) r.run();
            });
        }
    }

    private int color(int id) {
        return ContextCompat.getColor(requireContext(), id);
    }

    private void toast(int id) {
        Toast.makeText(requireContext(), id, Toast.LENGTH_SHORT).show();
    }
}

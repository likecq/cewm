package ru.erhoof.cewm;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.MeteringRectangle;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import zxingcpp.BarcodeReader;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Camera preview. Codes are decoded continuously; a tap refocuses on that spot. */
public class ScanActivity extends Activity implements TextureView.SurfaceTextureListener {
    private TextureView preview;
    private TextView hint;
    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private CaptureRequest.Builder previewReq;
    private Surface previewSurface;
    private Size previewSize = new Size(1920, 1080);
    private Rect sensor;
    private int sensorOrientation;
    private boolean afSupported = true;
    private final AtomicBoolean decoding = new AtomicBoolean(false);
    private final AtomicBoolean done = new AtomicBoolean(false);
    private BarcodeReader decoder;
    private BarcodeReader.Options qrOptions;
    private BarcodeReader.Options codeOptions;
    private Bitmap yBitmap;
    private byte[] yData;
    private byte[] rowBuf;
    private int missFrames;
    private long lastFocusAt;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        qrOptions = readerOptions(matrixFormats(), true, BarcodeReader.Binarizer.LOCAL_AVERAGE);
        codeOptions = readerOptions(pdaFormats(), false, BarcodeReader.Binarizer.LOCAL_AVERAGE);
        decoder = new BarcodeReader(qrOptions);

        FrameLayout root = new FrameLayout(this);
        preview = new TextureView(this);
        preview.setSurfaceTextureListener(this);
        preview.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_UP) focusAndScan(ev.getX(), ev.getY());
            return true;
        });
        root.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        hint = new TextView(this);
        hint.setText("对准条码即可识别，点屏幕可对焦");
        hint.setTextColor(0xFFFFFFFF);
        hint.setTextSize(18);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        hp.topMargin = 48;
        root.addView(hint, hp);

        Button scan = new Button(this);
        scan.setText("重新对焦");
        scan.setTextSize(20);
        scan.setOnClickListener(v -> focusAndScan(preview.getWidth() / 2f, preview.getHeight() / 2f));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sp.bottomMargin = 140;
        root.addView(scan, sp);

        Button cancel = new Button(this);
        cancel.setText("取消");
        cancel.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cp.bottomMargin = 48;
        root.addView(cancel, cp);
        setContentView(root);

        camThread = new HandlerThread("cewm-scan");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surface, int w, int h) {
        openCamera();
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}

    private void setHint(String text) {
        runOnUiThread(() -> hint.setText(text));
    }

    private void focusAndScan(float x, float y) {
        if (done.get() || session == null || previewReq == null) return;
        setHint("对焦中");
        camHandler.post(() -> triggerFocus(x, y));
        camHandler.postDelayed(() -> {
            if (!done.get()) setHint("对准条码即可识别，点屏幕可对焦");
        }, 700);
    }

    private void triggerFocus(float x, float y) {
        if (session == null || camera == null || previewReq == null) return;
        try {
            if (afSupported && sensor != null && preview.getWidth() > 0 && preview.getHeight() > 0) {
                int cx = sensor.left + (int) (x / preview.getWidth() * sensor.width());
                int cy = sensor.top + (int) (y / preview.getHeight() * sensor.height());
                int half = Math.max(80, Math.min(sensor.width(), sensor.height()) / 10);
                Rect area = new Rect(
                        clamp(cx - half, sensor.left, sensor.right - 1),
                        clamp(cy - half, sensor.top, sensor.bottom - 1),
                        clamp(cx + half, sensor.left + 1, sensor.right),
                        clamp(cy + half, sensor.top + 1, sensor.bottom));
                MeteringRectangle rect = new MeteringRectangle(area, MeteringRectangle.METERING_WEIGHT_MAX);
                previewReq.set(CaptureRequest.CONTROL_AF_REGIONS, new MeteringRectangle[]{rect});
                previewReq.set(CaptureRequest.CONTROL_AE_REGIONS, new MeteringRectangle[]{rect});
                previewReq.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);
                previewReq.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
                session.capture(previewReq.build(), null, camHandler);
                previewReq.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
                session.setRepeatingRequest(previewReq.build(), null, camHandler);
            }
        } catch (CameraAccessException ignored) {
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private void openCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "需要相机权限才能扫码", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        CameraManager mgr = (CameraManager) getSystemService(CAMERA_SERVICE);
        try {
            String id = null;
            for (String cand : mgr.getCameraIdList()) {
                CameraCharacteristics ch = mgr.getCameraCharacteristics(cand);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) { id = cand; break; }
                if (id == null) id = cand;
            }
            if (id == null) { finish(); return; }
            CameraCharacteristics ch = mgr.getCameraCharacteristics(id);
            sensor = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            Integer orientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = orientation == null ? 0 : orientation;
            int[] modes = ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            afSupported = false;
            if (modes != null) {
                for (int mode : modes) if (mode == CameraCharacteristics.CONTROL_AF_MODE_AUTO) afSupported = true;
            }
            Size[] sizes = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    .getOutputSizes(ImageFormat.YUV_420_888);
            previewSize = pickSize(sizes);
            reader = ImageReader.newInstance(previewSize.getWidth(), previewSize.getHeight(), ImageFormat.YUV_420_888, 3);
            reader.setOnImageAvailableListener(this::onImage, camHandler);
            mgr.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice c) {
                    camera = c;
                    startSession();
                }
                @Override public void onDisconnected(CameraDevice c) { c.close(); camera = null; }
                @Override public void onError(CameraDevice c, int error) { c.close(); camera = null; finish(); }
            }, camHandler);
        } catch (CameraAccessException | SecurityException e) {
            Toast.makeText(this, "无法打开相机", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private static Size pickSize(Size[] sizes) {
        Size best = sizes[0];
        int bestScore = Integer.MIN_VALUE;
        for (Size s : sizes) {
            int w = s.getWidth(), h = s.getHeight();
            if (w < 1280 || h < 720 || w > 2560 || h > 1440) continue;
            // Higher resolution keeps small QR modules readable. Prefer 2560x1440 when the camera offers it.
            int score = w * h;
            if (w == 2560 && h == 1440) score += 10000000;
            if (score > bestScore) { best = s; bestScore = score; }
        }
        if (bestScore == Integer.MIN_VALUE) {
            int fallback = Integer.MAX_VALUE;
            for (Size s : sizes) {
                int score = Math.abs(s.getWidth() * s.getHeight() - 1280 * 720);
                if (s.getWidth() >= 640 && s.getWidth() <= 2560 && score < fallback) {
                    best = s;
                    fallback = score;
                }
            }
        }
        return best;
    }

    private void startSession() {
        if (camera == null || preview.getSurfaceTexture() == null || reader == null) return;
        try {
            SurfaceTexture st = preview.getSurfaceTexture();
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            previewSurface = new Surface(st);
            Surface readerSurface = reader.getSurface();
            camera.createCaptureSession(Arrays.asList(previewSurface, readerSurface),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            session = s;
                            try {
                                previewReq = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                previewReq.addTarget(previewSurface);
                                previewReq.addTarget(readerSurface);
                                previewReq.set(CaptureRequest.CONTROL_AF_MODE,
                                        afSupported ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                                : CaptureRequest.CONTROL_AF_MODE_OFF);
                                previewReq.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                previewReq.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);
                                previewReq.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
                                session.setRepeatingRequest(previewReq.build(), null, camHandler);
                                setHint("对准条码即可识别，点屏幕可对焦");
                            } catch (CameraAccessException ignored) {}
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            setHint("相机预览失败");
                            finish();
                        }
                    }, camHandler);
        } catch (CameraAccessException ignored) {
            finish();
        }
    }

    private void onImage(ImageReader r) {
        Image image = r.acquireLatestImage();
        if (image == null) return;
        if (done.get() || !decoding.compareAndSet(false, true)) {
            image.close();
            return;
        }
        try {
            String text = decode(image);
            if (text != null && done.compareAndSet(false, true)) {
                final String value = text;
                runOnUiThread(() -> {
                    ScanBridge.offer(value);
                    finish();
                });
            } else if (text == null) {
                missFrames++;
                long now = System.currentTimeMillis();
                if (missFrames == 8 || (missFrames > 8 && now - lastFocusAt > 1800)) {
                    lastFocusAt = now;
                    triggerFocus(preview.getWidth() / 2f, preview.getHeight() / 2f);
                }
            }
        } catch (Exception ignored) {
        } finally {
            image.close();
            decoding.set(false);
        }
    }

    private void compactY(Image image) {
        Image.Plane y = image.getPlanes()[0];
        ByteBuffer buf = y.getBuffer();
        int width = image.getWidth(), height = image.getHeight();
        int rowStride = y.getRowStride();
        int pixelStride = y.getPixelStride();
        int need = width * height;
        if (yData == null || yData.length != need) yData = new byte[need];
        if (pixelStride == 1 && rowStride == width) {
            buf.get(yData, 0, Math.min(buf.remaining(), yData.length));
            return;
        }
        int rowNeed = Math.max(rowStride, width * Math.max(pixelStride, 1));
        if (rowBuf == null || rowBuf.length < rowNeed) rowBuf = new byte[rowNeed];
        for (int i = 0; i < height; i++) {
            int n = Math.min(rowBuf.length, buf.remaining());
            if (n <= 0) break;
            buf.get(rowBuf, 0, n);
            if (pixelStride == 1) {
                System.arraycopy(rowBuf, 0, yData, i * width, Math.min(width, n));
            } else {
                for (int x = 0; x < width; x++) {
                    int at = x * pixelStride;
                    yData[i * width + x] = at < n ? rowBuf[at] : 0;
                }
            }
        }
    }

    private String decode(Image image) {
        int width = image.getWidth(), height = image.getHeight();
        compactY(image);
        if (yBitmap == null || yBitmap.getWidth() != width || yBitmap.getHeight() != height) {
            if (yBitmap != null) yBitmap.recycle();
            yBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8);
        }
        yBitmap.copyPixelsFromBuffer(ByteBuffer.wrap(yData));

        int side = Math.min(width, height) * 3 / 4;
        int left = (width - side) / 2;
        int top = (height - side) / 2;
        Rect center = new Rect(left, top, left + side, top + side);
        String text = read(qrOptions, center);
        if (text != null) return text;
        text = read(codeOptions, new Rect(0, 0, width, height));
        if (text != null) return text;
        if ((missFrames & 1) == 1) {
            qrOptions.setBinarizer(BarcodeReader.Binarizer.GLOBAL_HISTOGRAM);
            qrOptions.setTryDenoise(true);
            text = read(qrOptions, center);
            qrOptions.setBinarizer(BarcodeReader.Binarizer.LOCAL_AVERAGE);
            qrOptions.setTryDenoise(true);
        }
        return text;
    }

    private String read(BarcodeReader.Options options, Rect crop) {
        decoder.setOptions(options);
        List<BarcodeReader.Result> hits = decoder.read(yBitmap, crop, sensorOrientation);
        for (BarcodeReader.Result hit : hits) {
            if (hit.getError() != null) continue;
            String text = hit.getText();
            if (text != null && !text.isEmpty()) {
                Log.i("ACE-Scan", hit.getFormat() + " " + decoder.getLastReadTime() + "ms " + previewSize.getWidth() + "x" + previewSize.getHeight());
                return text;
            }
        }
        return null;
    }

    private static Set<BarcodeReader.Format> matrixFormats() {
        Set<BarcodeReader.Format> formats = new HashSet<>();
        formats.add(BarcodeReader.Format.QR_CODE);
        formats.add(BarcodeReader.Format.QR_CODE_MODEL_1);
        formats.add(BarcodeReader.Format.QR_CODE_MODEL_2);
        formats.add(BarcodeReader.Format.MICRO_QR_CODE);
        formats.add(BarcodeReader.Format.RMQR_CODE);
        formats.add(BarcodeReader.Format.DATA_MATRIX);
        formats.add(BarcodeReader.Format.AZTEC);
        return formats;
    }

    private static Set<BarcodeReader.Format> pdaFormats() {
        Set<BarcodeReader.Format> formats = matrixFormats();
        formats.add(BarcodeReader.Format.PDF_417);
        formats.add(BarcodeReader.Format.CODE_128);
        formats.add(BarcodeReader.Format.CODE_39);
        formats.add(BarcodeReader.Format.CODE_93);
        formats.add(BarcodeReader.Format.EAN_13);
        formats.add(BarcodeReader.Format.EAN_8);
        formats.add(BarcodeReader.Format.UPC_A);
        formats.add(BarcodeReader.Format.UPC_E);
        formats.add(BarcodeReader.Format.ITF);
        formats.add(BarcodeReader.Format.CODABAR);
        return formats;
    }

    private static BarcodeReader.Options readerOptions(Set<BarcodeReader.Format> formats, boolean denoise,
                                                      BarcodeReader.Binarizer binarizer) {
        return new BarcodeReader.Options(
                formats,
                true, true, true, true, denoise, false,
                binarizer,
                2, 400, 2, 1, false, true, false, false, false,
                BarcodeReader.EanAddOnSymbol.IGNORE,
                BarcodeReader.TextMode.PLAIN);
    }

    @Override
    protected void onPause() {
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ScanBridge.cancelOpen();
        if (camThread != null) {
            camThread.quitSafely();
            camThread = null;
        }
        super.onDestroy();
    }

    private void closeCamera() {
        try { if (session != null) session.close(); } catch (Exception ignored) {}
        session = null;
        previewReq = null;
        if (camera != null) { camera.close(); camera = null; }
        if (reader != null) { reader.close(); reader = null; }
    }
}

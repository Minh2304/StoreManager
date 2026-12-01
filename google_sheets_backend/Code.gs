/**
 * ============================================================================
 * AFADA ĐỒ UỐNG - HỆ THỐNG ĐĂNG NHẬP, OTP GMAIL & ĐA CƠ SỞ DỮ LIỆU GOOGLE SHEETS
 * ============================================================================
 * Các tính năng tự động của Script này:
 * 1. Đăng ký tài khoản mới + Gửi mã OTP 6 số thật về Gmail (MailApp.sendEmail).
 * 2. Đăng nhập bằng Gmail + Mật khẩu trên nhiều thiết bị KHÔNG CẦN xác thực lại.
 * 3. Quên mật khẩu: Gửi mã OTP 6 số về Gmail và đặt lại mật khẩu mới.
 * 4. Quản lý danh sách Cửa hàng (Databases) theo từng Gmail:
 *    - Nhấn nút (+) đặt tên cửa hàng -> Tự động tạo 1 file Google Spreadsheet mới
 *      trên Google Drive (SpreadsheetApp.create) và chia sẻ quyền chỉnh sửa thẳng
 *      vào Gmail của người dùng!
 *    - Mỗi cửa hàng có đầy đủ 6 bảng: Products, ProductUnits, Customers, Orders,
 *      OrderItems, DebtTransactions.
 * ============================================================================
 */

const SYSTEM_SHEETS = {
  ACCOUNTS: 'Sys_Accounts',
  OTP_CODES: 'Sys_OtpCodes',
  DATABASES: 'Sys_Databases'
};

const STORE_SHEET_HEADERS = {
  SanPham: [
    'Ma_SP', 'Ten_San_Pham', 'Danh_Muc', 'Don_Vi_Co_Ban',
    'Gia_Von_Co_Ban', 'Gia_Ban_Co_Ban', 'Ton_Kho',
    'Canh_Bao_Ton', 'Anh', 'Cap_Nhat'
  ],
  DonViTinh: [
    'Ma_DVT', 'Ma_SP', 'Don_Vi', 'Quy_Doi',
    'Gia_Ban', 'Gia_Von', 'Ma_Vach', 'Mac_Dinh'
  ],
  KhachHang: [
    'Ma_KH', 'Ten_Khach_Hang', 'So_Dien_Thoai', 'Dia_Chi',
    'Tong_No', 'Ghi_Chu_Vo_Ket', 'Cap_Nhat'
  ],
  HoaDon: [
    'Ma_Hoa_Don', 'Ngay_Ban', 'Ma_KH', 'Ten_Khach_Hang',
    'Tong_Tien', 'Giam_Gia', 'Thanh_Tien', 'Da_Thanh_Toan',
    'Con_No', 'Hinh_Thuc_TT', 'Ghi_Chu'
  ],
  ChiTietHoaDon: [
    'Ma_Dong', 'Ma_Hoa_Don', 'Ma_SP', 'Ten_San_Pham',
    'Ma_DVT', 'Don_Vi', 'Quy_Doi', 'So_Luong',
    'Don_Gia', 'Gia_Von', 'Thanh_Tien'
  ],
  CongNo: [
    'Ma_GD', 'Ngay_GD', 'Ma_KH', 'Ten_Khach_Hang',
    'So_Tien', 'Loai_GD', 'Ghi_Chu'
  ],
  ThuChi: [
    'Ma_Phieu', 'Ngay_GD', 'Loai_Phieu', 'Danh_Muc',
    'So_Tien', 'Hinh_Thuc_TT', 'Ghi_Chu', 'Ma_Don_Lien_Ket'
  ],
  NhanVien: [
    'Ma_NV', 'Ten_Nhan_Vien', 'So_Dien_Thoai', 'Chuc_Vu',
    'Luong_Ngay', 'Trang_Thai', 'Ngay_Tao'
  ],
  ChamCong: [
    'Ma_CC', 'Ngay', 'Ma_NV', 'Ten_Nhan_Vien',
    'Gio_Vao', 'Gio_Ra', 'So_Cong', 'Tang_Ca_Gio', 'Ghi_Chu', 'Cap_Nhat'
  ],
  ChiaSeQuyen: [
    'Ma_Chia_Se', 'Gmail_Nhan', 'Ma_Code',
    'Quyen_Ban_Hang', 'Quyen_Cai_Dat', 'Quyen_Database',
    'Het_Han', 'Trang_Thai', 'Ngay_Tao'
  ]
};

/**
 * Chạy hàm này 1 lần đầu tiên để khởi tạo các bảng Hệ thống và Cửa hàng mặc định
 */
function setupSheets() {
  const masterSs = SpreadsheetApp.getActiveSpreadsheet();
  ensureSystemSheets(masterSs);
  ensureStoreSheets(masterSs);
}

function ensureSystemSheets(ss) {
  initSheetWithHeaders(ss, SYSTEM_SHEETS.ACCOUNTS, ['email', 'password', 'createdAt']);
  initSheetWithHeaders(ss, SYSTEM_SHEETS.OTP_CODES, ['email', 'otp', 'expiresAt']);
  initSheetWithHeaders(ss, SYSTEM_SHEETS.DATABASES, ['dbId', 'ownerEmail', 'dbName', 'spreadsheetId', 'spreadsheetUrl', 'createdAt']);
}

function ensureStoreSheets(ss) {
  Object.keys(STORE_SHEET_HEADERS).forEach(sheetName => {
    initSheetWithHeaders(ss, sheetName, STORE_SHEET_HEADERS[sheetName]);
  });
}

function initSheetWithHeaders(ss, sheetName, headers) {
  let sheet = ss.getSheetByName(sheetName);
  if (!sheet) {
    sheet = ss.insertSheet(sheetName);
  }
  if (sheet.getLastRow() === 0) {
    sheet.getRange(1, 1, 1, headers.length).setValues([headers]);
    const headerRange = sheet.getRange(1, 1, 1, headers.length);
    headerRange.setBackground('#0D47A1');
    headerRange.setFontColor('#FFFFFF');
    headerRange.setFontWeight('bold');
    sheet.setFrozenRows(1);
  }
}

/**
 * Xử lý GET Request:
 * - ?action=ping
 * - ?action=listDbs&email=...
 * - ?action=pullAll&dbId=...
 */
function doGet(e) {
  const masterSs = SpreadsheetApp.getActiveSpreadsheet();
  ensureSystemSheets(masterSs);

  const action = (e && e.parameter && e.parameter.action) ? e.parameter.action : 'pullAll';

  if (action === 'ping') {
    return jsonResponse({
      status: 'success',
      message: 'Kết nối Google Sheets thành công!',
      spreadsheetName: masterSs.getName()
    });
  }

  if (action === 'listDbs') {
    const email = ((e && e.parameter && e.parameter.email) || '').trim().toLowerCase();
    const allDbs = readSheetObjects(masterSs, SYSTEM_SHEETS.DATABASES);
    const userDbs = email ? allDbs.filter(d => String(d.ownerEmail).toLowerCase() === email) : allDbs;
    return jsonResponse({
      status: 'success',
      databases: userDbs
    });
  }

  const dbId = (e && e.parameter && e.parameter.dbId) ? e.parameter.dbId : '';
  const targetSs = getTargetSpreadsheet(masterSs, dbId);
  ensureStoreSheets(targetSs);

  const payload = {
    status: 'success',
    spreadsheetName: targetSs.getName(),
    products: readStoreTableObjects(targetSs, 'SanPham', 'Products', 'SanPham'),
    productUnits: readStoreTableObjects(targetSs, 'DonViTinh', 'ProductUnits', 'DonViTinh'),
    customers: readStoreTableObjects(targetSs, 'KhachHang', 'Customers', 'KhachHang'),
    orders: readStoreTableObjects(targetSs, 'HoaDon', 'Orders', 'HoaDon'),
    orderItems: readStoreTableObjects(targetSs, 'ChiTietHoaDon', 'OrderItems', 'ChiTietHoaDon'),
    debtTransactions: readStoreTableObjects(targetSs, 'CongNo', 'DebtTransactions', 'CongNo'),
    cashflowTransactions: readStoreTableObjects(targetSs, 'ThuChi', 'CashflowTransactions', 'ThuChi'),
    employees: readStoreTableObjects(targetSs, 'NhanVien', 'Employees', 'NhanVien'),
    attendanceRecords: readStoreTableObjects(targetSs, 'ChamCong', 'Attendance', 'ChamCong')
  };

  return jsonResponse(payload);
}

/**
 * Xử lý POST Request cho Đăng nhập, Đăng ký OTP, Quên mật khẩu, Tạo Database & Đồng bộ
 */
function doPost(e) {
  try {
    const masterSs = SpreadsheetApp.getActiveSpreadsheet();
    ensureSystemSheets(masterSs);

    const body = JSON.parse(e.postData.contents);
    const action = body.action || 'pushAll';

    // 1. GỬI MÃ OTP XÁC THỰC VỀ EMAIL (Dùng cho Đăng ký & Quên mật khẩu)
    if (action === 'sendOtp') {
      const email = String(body.email || '').trim().toLowerCase();
      if (!email) return jsonResponse({ status: 'error', message: 'Vui lòng nhập Email!' });

      const otp = Math.floor(100000 + Math.random() * 900000).toString();
      const expiresAt = new Date().getTime() + 10 * 60 * 1000; // Hiệu lực 10 phút

      const otpList = readSheetObjects(masterSs, SYSTEM_SHEETS.OTP_CODES)
        .filter(item => String(item.email).toLowerCase() !== email);
      otpList.push({ email: email, otp: otp, expiresAt: expiresAt });
      overwriteSheetObjects(masterSs, SYSTEM_SHEETS.OTP_CODES, ['email', 'otp', 'expiresAt'], otpList);

      try {
        MailApp.sendEmail({
          to: email,
          subject: '[AFaDa Đồ Uống] Mã xác thực: ' + otp,
          body: 'Xin chào,\n\nMã xác thực (OTP) của bạn là: ' + otp + '\n\nMã có hiệu lực trong 10 phút.'
        });
      } catch (mailErr) {
        // Trường hợp chạy thử chưa cấp quyền MailApp thì trả kèm mã trong message
        return jsonResponse({
          status: 'success',
          message: 'Mã xác thực của bạn là: ' + otp,
          debugOtp: otp
        });
      }

      return jsonResponse({
        status: 'success',
        message: 'Đã gửi mã 6 số vào Email ' + email
      });
    }

    // 2. ĐĂNG KÝ TÀI KHOẢN (Cần kiểm tra mã OTP)
    if (action === 'register') {
      const email = String(body.email || '').trim().toLowerCase();
      const password = String(body.password || '').trim();
      const otp = String(body.otp || '').trim();

      if (!verifyOtpCode(masterSs, email, otp)) {
        return jsonResponse({ status: 'error', message: 'Mã xác thực 6 số không đúng!' });
      }

      const accounts = readSheetObjects(masterSs, SYSTEM_SHEETS.ACCOUNTS);
      if (accounts.some(acc => String(acc.email).toLowerCase() === email)) {
        return jsonResponse({ status: 'error', message: 'Email này đã được đăng ký rồi!' });
      }

      accounts.push({
        email: email,
        password: password,
        createdAt: new Date().getTime()
      });
      overwriteSheetObjects(masterSs, SYSTEM_SHEETS.ACCOUNTS, ['email', 'password', 'createdAt'], accounts);

      return jsonResponse({
        status: 'success',
        message: 'Đăng ký thành công!',
        databases: []
      });
    }

    // 3. QUÊN MẬT KHẨU (Cần kiểm tra mã OTP)
    if (action === 'resetPassword') {
      const email = String(body.email || '').trim().toLowerCase();
      const newPassword = String(body.newPassword || '').trim();
      const otp = String(body.otp || '').trim();

      if (!verifyOtpCode(masterSs, email, otp)) {
        return jsonResponse({ status: 'error', message: 'Mã xác thực 6 số không đúng!' });
      }

      const accounts = readSheetObjects(masterSs, SYSTEM_SHEETS.ACCOUNTS);
      let found = false;
      accounts.forEach(acc => {
        if (String(acc.email).toLowerCase() === email) {
          acc.password = newPassword;
          found = true;
        }
      });
      if (!found) {
        accounts.push({ email: email, password: newPassword, createdAt: new Date().getTime() });
      }
      overwriteSheetObjects(masterSs, SYSTEM_SHEETS.ACCOUNTS, ['email', 'password', 'createdAt'], accounts);

      return jsonResponse({
        status: 'success',
        message: 'Đã đổi mật khẩu mới thành công!'
      });
    }

    // 4. ĐĂNG NHẬP BẰNG EMAIL + MẬT KHẨU (KIỂM TRA TÀI KHOẢN ĐÃ ĐĂNG KÝ)
    if (action === 'login') {
      const email = String(body.email || '').trim().toLowerCase();
      const password = String(body.password || '').trim();

      const accounts = readSheetObjects(masterSs, SYSTEM_SHEETS.ACCOUNTS);
      const existingEmail = accounts.find(acc => String(acc.email).toLowerCase() === email);
      if (!existingEmail) {
        return jsonResponse({ status: 'error', message: 'Email này chưa được đăng ký! Vui lòng bấm Đăng ký mới.' });
      }
      if (String(existingEmail.password) !== password) {
        return jsonResponse({ status: 'error', message: 'Sai mật khẩu!' });
      }

      const allDbs = readSheetObjects(masterSs, SYSTEM_SHEETS.DATABASES);
      const userDbs = allDbs.filter(d => String(d.ownerEmail).toLowerCase() === email);

      return jsonResponse({
        status: 'success',
        message: 'Đăng nhập thành công!',
        databases: userDbs
      });
    }

    // 5. TẠO DATABASE MỚI TRÊN GOOGLE DRIVE / GMAIL CỦA NGƯỜI DÙNG
    if (action === 'createDb') {
      const email = String(body.email || '').trim().toLowerCase();
      const dbName = String(body.dbName || 'Cửa Hàng Mới').trim();
      const dbId = body.dbId || ('DB_' + new Date().getTime());

      // Tự động tạo 1 file Google Spreadsheet mới với đúng tên của Cửa hàng
      const newSs = SpreadsheetApp.create(dbName);
      ensureStoreSheets(newSs);

      // Chia sẻ thẳng vào Gmail của người dùng để họ thấy trong Google Drive / Sheets
      try {
        if (email && email.includes('@')) {
          newSs.addEditor(email);
        }
      } catch (shareErr) {
        // Bỏ qua nếu email chính là chủ sở hữu hiện tại
      }

      const allDbs = readSheetObjects(masterSs, SYSTEM_SHEETS.DATABASES);
      const newRecord = {
        dbId: dbId,
        ownerEmail: email,
        dbName: dbName,
        spreadsheetId: newSs.getId(),
        spreadsheetUrl: newSs.getUrl(),
        createdAt: new Date().getTime()
      };
      allDbs.push(newRecord);
      overwriteSheetObjects(
        masterSs,
        SYSTEM_SHEETS.DATABASES,
        ['dbId', 'ownerEmail', 'dbName', 'spreadsheetId', 'spreadsheetUrl', 'createdAt'],
        allDbs
      );

      return jsonResponse({
        status: 'success',
        message: 'Đã tự động tạo Google Sheet "' + dbName + '" trên Gmail!',
        database: newRecord
      });
    }

    // 5B. XÓA CỬA HÀNG (DATABASE) KHI NGƯỜI DÙNG XÁC NHẬN ĐÚNG MẬT KHẨU ĐĂNG NHẬP
    if (action === 'deleteDb') {
      const email = String(body.email || '').trim().toLowerCase();
      const password = String(body.password || '').trim();
      const dbId = String(body.dbId || '').trim();

      const accounts = readSheetObjects(masterSs, SYSTEM_SHEETS.ACCOUNTS);
      const matchedAcc = accounts.find(acc => String(acc.email).toLowerCase() === email);
      if (matchedAcc && String(matchedAcc.password) !== password) {
        return jsonResponse({ status: 'error', message: 'Mật khẩu đăng nhập không đúng!' });
      }

      const allDbs = readSheetObjects(masterSs, SYSTEM_SHEETS.DATABASES);
      const targetDb = allDbs.find(d => String(d.dbId) === dbId);

      // Chuyển file Google Sheet của cửa hàng đó vào Thùng rác (Trash) trên Google Drive
      if (targetDb && targetDb.spreadsheetId) {
        try {
          DriveApp.getFileById(String(targetDb.spreadsheetId)).setTrashed(true);
        } catch (trashErr) {
        }
      }

      const remainingDbs = allDbs.filter(d => String(d.dbId) !== dbId);
      overwriteSheetObjects(
        masterSs,
        SYSTEM_SHEETS.DATABASES,
        ['dbId', 'ownerEmail', 'dbName', 'spreadsheetId', 'spreadsheetUrl', 'createdAt'],
        remainingDbs
      );

      return jsonResponse({
        status: 'success',
        message: 'Đã xóa cửa hàng thành công!'
      });
    }

    // 6. ĐỒNG BỘ DỮ LIỆU BÁN HÀNG LÊN DATABASE ĐANG CHỌN (pushAll)
    const targetSs = getTargetSpreadsheet(masterSs, body.dbId || '');
    ensureStoreSheets(targetSs);

    if (body.products) {
      overwriteStoreTableObjects(targetSs, 'SanPham', 'SanPham', body.products);
    }
    if (body.productUnits) {
      overwriteStoreTableObjects(targetSs, 'DonViTinh', 'DonViTinh', body.productUnits);
    }
    if (body.customers) {
      overwriteStoreTableObjects(targetSs, 'KhachHang', 'KhachHang', body.customers);
    }
    if (body.orders) {
      overwriteStoreTableObjects(targetSs, 'HoaDon', 'HoaDon', body.orders);
    }
    if (body.orderItems) {
      overwriteStoreTableObjects(targetSs, 'ChiTietHoaDon', 'ChiTietHoaDon', body.orderItems);
    }
    if (body.debtTransactions) {
      overwriteStoreTableObjects(targetSs, 'CongNo', 'CongNo', body.debtTransactions);
    }
    if (body.cashflowTransactions) {
      overwriteStoreTableObjects(targetSs, 'ThuChi', 'ThuChi', body.cashflowTransactions);
    }
    if (body.employees) {
      overwriteStoreTableObjects(targetSs, 'NhanVien', 'NhanVien', body.employees);
    }
    if (body.attendanceRecords) {
      overwriteStoreTableObjects(targetSs, 'ChamCong', 'ChamCong', body.attendanceRecords);
    }

    return jsonResponse({
      status: 'success',
      message: 'Đã lưu lên Google Sheets thành công!',
      syncedAt: new Date().getTime()
    });
  } catch (err) {
    return jsonResponse({
      status: 'error',
      message: err.toString()
    });
  }
}

function getTargetSpreadsheet(masterSs, dbId) {
  if (!dbId) return masterSs;
  const allDbs = readSheetObjects(masterSs, SYSTEM_SHEETS.DATABASES);
  const matched = allDbs.find(d => String(d.dbId) === String(dbId));
  if (matched && matched.spreadsheetId) {
    try {
      return SpreadsheetApp.openById(String(matched.spreadsheetId));
    } catch (e) {
      return masterSs;
    }
  }
  return masterSs;
}

function verifyOtpCode(masterSs, email, otp) {
  if (!otp) return false;
  const otpList = readSheetObjects(masterSs, SYSTEM_SHEETS.OTP_CODES);
  const record = otpList.find(item => String(item.email).toLowerCase() === email && String(item.otp) === otp);
  if (!record) return false;
  return new Date().getTime() <= Number(record.expiresAt);
}

function readSheetObjects(ss, sheetName) {
  const sheet = ss.getSheetByName(sheetName);
  if (!sheet || sheet.getLastRow() <= 1) return [];
  const data = sheet.getDataRange().getValues();
  const headers = data[0];
  const result = [];

  for (let i = 1; i < data.length; i++) {
    const row = data[i];
    if (row[0] === '' || row[0] === null) continue;
    const obj = {};
    for (let j = 0; j < headers.length; j++) {
      obj[headers[j]] = row[j];
    }
    result.push(obj);
  }
  return result;
}

function overwriteSheetObjects(ss, sheetName, headers, items) {
  let sheet = ss.getSheetByName(sheetName);
  if (!sheet) {
    sheet = ss.insertSheet(sheetName);
  }
  sheet.clearContents();
  sheet.getRange(1, 1, 1, headers.length).setValues([headers]);

  if (!items || items.length === 0) return;

  const rows = items.map(item => {
    return headers.map(h => (item[h] !== undefined && item[h] !== null) ? item[h] : '');
  });

  sheet.getRange(2, 1, rows.length, headers.length).setValues(rows);
}

const STORE_FIELD_KEY_MAPS = {
  SanPham: { Ma_SP: 'productId', Ten_San_Pham: 'name', Danh_Muc: 'category', Don_Vi_Co_Ban: 'baseUnit', Gia_Von_Co_Ban: 'baseCostPrice', Gia_Ban_Co_Ban: 'baseSellPrice', Ton_Kho: 'stockBaseQty', Canh_Bao_Ton: 'minStockAlert', Anh: 'imageUri', Cap_Nhat: 'updatedAt' },
  DonViTinh: { Ma_DVT: 'unitId', Ma_SP: 'productId', Don_Vi: 'unitName', Quy_Doi: 'conversionRate', Gia_Ban: 'sellPrice', Gia_Von: 'costPrice', Ma_Vach: 'barcode', Mac_Dinh: 'isDefault' },
  KhachHang: { Ma_KH: 'customerId', Ten_Khach_Hang: 'name', So_Dien_Thoai: 'phone', Dia_Chi: 'address', Tong_No: 'totalDebt', Ghi_Chu_Vo_Ket: 'emptyCrateNote', Cap_Nhat: 'updatedAt' },
  HoaDon: { Ma_Hoa_Don: 'orderId', Ngay_Ban: 'orderDate', Ma_KH: 'customerId', Ten_Khach_Hang: 'customerName', Tong_Tien: 'totalAmount', Giam_Gia: 'discount', Thanh_Tien: 'finalAmount', Da_Thanh_Toan: 'paidAmount', Con_No: 'debtAmount', Hinh_Thuc_TT: 'paymentMethod', Ghi_Chu: 'note' },
  ChiTietHoaDon: { Ma_Dong: 'itemId', Ma_Hoa_Don: 'orderId', Ma_SP: 'productId', Ten_San_Pham: 'productName', Ma_DVT: 'unitId', Don_Vi: 'unitName', Quy_Doi: 'conversionRate', So_Luong: 'quantity', Don_Gia: 'unitPrice', Gia_Von: 'costPrice', Thanh_Tien: 'lineTotal' },
  CongNo: { Ma_GD: 'transId', Ngay_GD: 'date', Ma_KH: 'customerId', Ten_Khach_Hang: 'customerName', So_Tien: 'amount', Loai_GD: 'type', Ghi_Chu: 'note' },
  ThuChi: { Ma_Phieu: 'transId', Ngay_GD: 'date', Loai_Phieu: 'type', Danh_Muc: 'category', So_Tien: 'amount', Hinh_Thuc_TT: 'paymentMethod', Ghi_Chu: 'note', Ma_Don_Lien_Ket: 'refOrderId' },
  NhanVien: { Ma_NV: 'employeeId', Ten_Nhan_Vien: 'name', So_Dien_Thoai: 'phone', Chuc_Vu: 'role', Luong_Ngay: 'dailyWage', Trang_Thai: 'isActive', Ngay_Tao: 'createdAt' },
  ChamCong: { Ma_CC: 'recordId', Ngay: 'dateKey', Ma_NV: 'employeeId', Ten_Nhan_Vien: 'employeeName', Gio_Vao: 'checkInTime', Gio_Ra: 'checkOutTime', So_Cong: 'workUnits', Tang_Ca_Gio: 'overtimeHours', Ghi_Chu: 'note', Cap_Nhat: 'updatedAt' },
  ChiaSeQuyen: { Ma_Chia_Se: 'shareId', Gmail_Nhan: 'targetEmail', Ma_Code: 'shareCode', Quyen_Ban_Hang: 'canSell', Quyen_Cai_Dat: 'canSettings', Quyen_Database: 'canDatabase', Het_Han: 'expiresAt', Trang_Thai: 'status', Ngay_Tao: 'createdAt' }
};

function readStoreTableObjects(ss, primarySheet, legacySheet, tableKey) {
  const sheetName = ss.getSheetByName(primarySheet) ? primarySheet : legacySheet;
  const rawRows = readSheetObjects(ss, sheetName);
  const map = STORE_FIELD_KEY_MAPS[tableKey] || {};
  return rawRows.map(row => {
    const mapped = {};
    Object.keys(row).forEach(col => {
      const modelKey = map[col] || col;
      mapped[modelKey] = row[col];
    });
    return mapped;
  });
}

function overwriteStoreTableObjects(ss, sheetName, tableKey, items) {
  const headers = STORE_SHEET_HEADERS[tableKey];
  const map = STORE_FIELD_KEY_MAPS[tableKey] || {};
  let sheet = ss.getSheetByName(sheetName);
  if (!sheet) {
    sheet = ss.insertSheet(sheetName);
  }
  sheet.clearContents();
  sheet.getRange(1, 1, 1, headers.length).setValues([headers]);

  if (!items || items.length === 0) return;

  const rows = items.map(item => {
    return headers.map(h => {
      const modelKey = map[h] || h;
      const val = (item[h] !== undefined && item[h] !== null) ? item[h] : item[modelKey];
      return (val !== undefined && val !== null) ? val : '';
    });
  });

  sheet.getRange(2, 1, rows.length, headers.length).setValues(rows);
}

function jsonResponse(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

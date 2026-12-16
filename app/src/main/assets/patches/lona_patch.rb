# LonaRPG Android Native Bridge (KGL2 C++ + DL/Input + Windows API shims)

module LonaOrigInput
  ORIG_UPDATE = Input.method(:update)
  ORIG_PRESS  = Input.method(:press?)
  @last_frame = -1

  DIR_MAP = {
    :LEFT  => 0x25,
    :UP    => 0x26,
    :RIGHT => 0x27,
    :DOWN  => 0x28
  }

  SDL_VK_MAP = {
    :LALT   => [0x12, 0xA4], :RALT   => [0x12, 0xA5],
    :LCTRL  => [0x11, 0xA2], :RCTRL  => [0x11, 0xA3],
    :LSHIFT => [0x10, 0xA0], :RSHIFT => [0x10, 0xA1],
    :BACKSPACE => [0x08], :TAB => [0x09], :RETURN => [0x0D],
    :ESCAPE => [0x1B], :SPACE => [0x20],
    :LEFT => [0x25], :UP => [0x26], :RIGHT => [0x27], :DOWN => [0x28],
    :N0 => [0x30], :N1 => [0x31], :N2 => [0x32], :N3 => [0x33], :N4 => [0x34],
    :N5 => [0x35], :N6 => [0x36], :N7 => [0x37], :N8 => [0x38], :N9 => [0x39],
    :A => [0x41], :B => [0x42], :C => [0x43], :D => [0x44], :E => [0x45],
    :F => [0x46], :G => [0x47], :H => [0x48], :I => [0x49], :J => [0x4A],
    :K => [0x4B], :L => [0x4C], :M => [0x4D], :N => [0x4E], :O => [0x4F],
    :P => [0x50], :Q => [0x51], :R => [0x52], :S => [0x53], :T => [0x54],
    :U => [0x55], :V => [0x56], :W => [0x57], :X => [0x58], :Y => [0x59],
    :Z => [0x5A],
    :F1 => [0x70], :F2 => [0x71], :F3 => [0x72], :F4 => [0x73],
    :F5 => [0x74], :F6 => [0x75], :F7 => [0x76], :F8 => [0x77],
    :F9 => [0x78], :F10 => [0x79], :F11 => [0x7A], :F12 => [0x7B]
  }

  def self.fill_keyboard_state(cptr)
    fc = Graphics.frame_count rescue -1
    if fc != @last_frame
      @last_frame = fc
      ORIG_UPDATE.call rescue nil
    end
    return unless cptr
    buf = cptr.bytes
    buf.fill(0)
    DIR_MAP.each do |sym, vk|
      buf[vk] = 0x80 if (ORIG_PRESS.call(sym) rescue false)
    end
    SDL_VK_MAP.each do |sym, vks|
      if (Input.pressex?(sym) rescue false)
        vks.each { |vk| buf[vk] = 0x80 }
      end
    end
  end
end

# Эмуляция удалённого в Ruby 3.1 модуля DL для 1000_Hime_AllKey.rb
unless defined?(DL)
  module DL
    PTRS = {}
    @next_id = 1000

    def self.malloc(size)
      @next_id += 1
      @next_id
    end

    class CPtr
      attr_reader :bytes, :size

      def initialize(addr, size = 256)
        @addr = addr.to_i
        @size = size.to_i
        @bytes = Array.new(@size, 0)
        DL::PTRS[@addr] = self
      end

      def [](idx)
        @bytes[idx].to_i
      end

      def []=(idx, val)
        @bytes[idx] = val.to_i & 0xFF
      end

      def to_i
        @addr
      end

      def to_s(len = @size)
        @bytes[0, len].pack("C*")
      end
      alias to_str to_s
    end
  end
end

module LonaKGLNativePrepend
  def version; KGLNative.version; end
  def load; KGLNative.load; end
  def blank(bitmap); bitmap ? KGLNative.blank(bitmap) : 0; end
  def clear(bitmap, color)
    return 0 unless bitmap
    c = color.is_a?(Integer) ? color : compressBGRA(color)
    c = c.to_i & 0xFFFFFFFF
    c -= 0x100000000 if c >= 0x80000000
    KGLNative.clear(bitmap, c)
  end
  def invert(bitmap); bitmap ? KGLNative.invert(bitmap) : 0; end
  def clone(target, source); (target && source) ? KGLNative.clone(target, source) : 0; end
  def compressAlpha(bitmap); bitmap ? KGLNative.compress_alpha(bitmap) : 0; end
  def bindFramebuffer(bitmap); bitmap ? KGLNative.bind_framebuffer(bitmap) : 0; end
  def unbindFramebuffer; KGLNative.unbind_framebuffer; end
  def clearFramebuffer; KGLNative.clear_framebuffer; end
  def bindShadowbuffer(bitmap); bitmap ? KGLNative.bind_shadowbuffer(bitmap) : 0; end
  def unbindShadowbuffer; KGLNative.unbind_shadowbuffer; end
  def lightBlending(enabled); KGLNative.light_blending(enabled ? (enabled == true ? 1 : enabled.to_i) : 0); end
  def softShadows(enabled); KGLNative.soft_shadows(enabled ? (enabled == true ? 1 : enabled.to_i) : 0); end
  def lightShader(light, tx, ty, opacity); light ? KGLNative.light_shader(light, tx.to_i, ty.to_i, opacity.to_i) : 0; end
  def shadowShaderH(x1, x2, y); KGLNative.shadow_shader_h(x1.to_i, x2.to_i, y.to_i); end
  def shadowShaderV(y1, y2, x); KGLNative.shadow_shader_v(y1.to_i, y2.to_i, x.to_i); end
  def shadowShaderW(y1, y2, x); KGLNative.shadow_shader_w(y1.to_i, y2.to_i, x.to_i); end
end

module LonaKGLBridge
  def self.bmp(id)
    return nil if id.nil?
    obj = ObjectSpace._id2ref(id)
    obj.is_a?(Bitmap) ? obj : nil
  rescue RangeError, TypeError
    nil
  end

  def self.dispatch(func, args)
    return 0 unless defined?(KGLNative)
    case func
    when "kglVersion"            then KGLNative.version
    when "kglLoad"               then KGLNative.load
    when "kglBlank"              then (b = bmp(args[0])) ? KGLNative.blank(b) : 0
    when "kglClear"
      if (b = bmp(args[0]))
        c = args[1].to_i & 0xFFFFFFFF
        c -= 0x100000000 if c >= 0x80000000
        KGLNative.clear(b, c)
      else
        0
      end
    when "kglInvert"             then (b = bmp(args[0])) ? KGLNative.invert(b) : 0
    when "kglClone"              then (d = bmp(args[0]); s = bmp(args[1]); d && s ? KGLNative.clone(d, s) : 0)
    when "kglCompressAlpha"      then (b = bmp(args[0])) ? KGLNative.compress_alpha(b) : 0
    when "kglBindFramebuffer"    then (b = bmp(args[0])) ? KGLNative.bind_framebuffer(b) : 0
    when "kglUnbindFramebuffer"  then KGLNative.unbind_framebuffer
    when "kglClearFramebuffer"   then KGLNative.clear_framebuffer
    when "kglBindShadowbuffer"   then (b = bmp(args[0])) ? KGLNative.bind_shadowbuffer(b) : 0
    when "kglUnbindShadowbuffer" then KGLNative.unbind_shadowbuffer
    when "kglLightBlending"      then KGLNative.light_blending(args[0].to_i)
    when "kglSoftShadows"        then KGLNative.soft_shadows(args[0].to_i)
    when "kglLightShader"        then (b = bmp(args[0])) ? KGLNative.light_shader(b, args[1].to_i, args[2].to_i, args[3].to_i) : 0
    when "kglShadowShaderH"      then KGLNative.shadow_shader_h(args[0].to_i, args[1].to_i, args[2].to_i)
    when "kglShadowShaderV"      then KGLNative.shadow_shader_v(args[0].to_i, args[1].to_i, args[2].to_i)
    when "kglShadowShaderW"      then KGLNative.shadow_shader_w(args[0].to_i, args[1].to_i, args[2].to_i)
    else 0
    end
  end
end


# LONA_XINPUT_BRIDGE: нативный мост XInputGetState -> mkxp-z Input::Controller (SDL2)
module LonaXInput
  BUTTON_MAP = [
    [:DPAD_UP,       0x0001],
    [:DPAD_DOWN,     0x0002],
    [:DPAD_LEFT,     0x0004],
    [:DPAD_RIGHT,    0x0008],
    [:START,         0x0010],
    [:BACK,          0x0020],
    [:LEFTSTICK,     0x0040],
    [:RIGHTSTICK,    0x0080],
    [:LEFTSHOULDER,  0x0100],
    [:RIGHTSHOULDER, 0x0200],
    [:A,             0x1000],
    [:B,             0x2000],
    [:X,             0x4000],
    [:Y,             0x8000]
  ]

  def self.connected?
    defined?(Input::Controller) && (Input::Controller.connected? rescue false)
  end

  def self.get_state(user_index, buf)
    return 1167 if user_index.to_i != 0 || !connected? # ERROR_DEVICE_NOT_CONNECTED

    buttons = 0
    BUTTON_MAP.each do |sym, mask|
      buttons |= mask if (Input::Controller.pressex?(sym) rescue false)
    end

    axes = (Input::Controller.raw_axes rescue nil) || [0, 0, 0, 0, 0, 0]
    # mkxp-z raw_axes returns SDL samples divided by 32767.0.
    lx = ( axes[0].to_f * 32767).round.clamp(-32768, 32767)
    ly = (-axes[1].to_f * 32767).round.clamp(-32768, 32767)
    rx = ( axes[2].to_f * 32767).round.clamp(-32768, 32767)
    ry = (-axes[3].to_f * 32767).round.clamp(-32768, 32767)
    buttons |= 0x0001 if ly > 16384
    buttons |= 0x0002 if ly < -16384
    buttons |= 0x0004 if lx < -16384
    buttons |= 0x0008 if lx > 16384
    trigs = (Input::Controller.axes_trigger rescue nil)
    if trigs.is_a?(Array) && trigs.size >= 2
      lt = (trigs[0].to_f.abs * 255).to_i.clamp(0, 255)
      rt = (trigs[1].to_f.abs * 255).to_i.clamp(0, 255)
    else
      lt = (axes[4].to_f * 255).round.clamp(0, 255)
      rt = (axes[5].to_f * 255).round.clamp(0, 255)
    end

    pkt = (Graphics.frame_count rescue 1) & 0xFFFFFFFF
    packed = [pkt, buttons, lt, rt, lx, ly, rx, ry].pack("LSCCssss")

    if buf.is_a?(String)
      buf[0, packed.bytesize] = packed
    elsif defined?(DL::CPtr) && buf.is_a?(DL::CPtr)
      packed.bytes.each_with_index { |b, i| buf.bytes[i] = b if i < buf.bytes.size }
    end
    0 # ERROR_SUCCESS
  end
end

class Win32API
  # The launcher can preload the generic INI reader before the Lona bridge.
  if method_defined?(:call) && respond_to?(:ini_value) && !method_defined?(:lona_ini_call)
    alias lona_ini_call call
  end

  def initialize(dll, func, import = "", export = "L", calltype = :stdcall)
    @dll = dll.to_s
    @func = func.to_s
    @export = export.to_s.upcase
    @is_kgl = @dll.downcase.include?("kgl2")
  end

  def call(*args)
    return LonaKGLBridge.dispatch(@func, args) if @is_kgl
    case @func
    when "XInputGetState"
      LonaXInput.get_state(args[0], args[1])
    when "XInputSetState"
      LonaXInput.connected? ? 0 : 1167
    when "GetKeyboardState"
      LonaOrigInput.fill_keyboard_state(DL::PTRS[args[0].to_i])
      1
    when "SetKeyboardState"
      1
    when "GetSystemMetrics"
      case args[0].to_i
      when 0 then 1280
      when 1 then 720
      else 0
      end
    when "GetClientRect", "GetWindowRect"
      args[1].replace([0, 0, 1280, 720].pack("l4")) if args[1].is_a?(String)
      1
    when "SystemParametersInfo"
      args[2].replace([0, 0, 1280, 720].pack("l4")) if args[2].is_a?(String)
      1
    when "GetCursorPos"
      if args[0].is_a?(String)
        mx = (Input.mouse_x rescue 0).to_i
        my = (Input.mouse_y rescue 0).to_i
        args[0].replace([mx, my].pack("l2"))
      end
      1
    when "FindWindow", "FindWindowEx"
      1
    when "GetCommandLine"
      ""
    when "GetPrivateProfileString", "GetPrivateProfileStringA", "GetPrivateProfileStringW",
         "WritePrivateProfileString", "WritePrivateProfileStringA"
      respond_to?(:lona_ini_call) ? lona_ini_call(*args) : 0
    when "GetKeyboardLayout"
      0x0409
    when "get_mouse_wheel"
      0
    else
      @export == "P" ? "" : 0
    end
  end
  alias Call call
end

module Graphics
  class << self
    unless method_defined?(:lona_orig_update)
      alias lona_orig_update update
      def update
        KGLNative.flush if defined?(KGLNative)
        lona_orig_update
      end
    end
  end
end

class Bitmap
  unless method_defined?(:lona_orig_dispose)
    alias lona_orig_dispose dispose
    def dispose
      KGLNative.forget(self) if defined?(KGLNative)
      lona_orig_dispose
    end
  end
end

# Замена рекурсивного JSON.next_token на цикл (фикс SystemStackError на Android)
module LonaFastJson
  class ParseError < StandardError; end
  TOKEN_RE = /"(?:\\.|[^"\\])*"|\/\/[^\n]*|\/\*[\s\S]*?\*\/|-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?|true\b|false\b|null\b|[\{\}\[\]:,]/
  ESC_MAP = { '"' => '"', '\\' => '\\', '/' => '/', 'b' => "\b", 'f' => "\f", 'n' => "\n", 'r' => "\r", 't' => "\t" }

  def self.parse(str)
    return nil unless str.is_a?(String)
    tokens = []
    str.scan(TOKEN_RE) do |tok|
      next if tok.getbyte(0) == 47
      tokens << tok
    end
    raise ParseError if tokens.empty?
    val, idx = parse_val(tokens, 0)
    raise ParseError unless idx == tokens.length
    val
  end

  def self.unescape(tok)
    s = tok.byteslice(1, tok.bytesize - 2)
    return s unless s.include?("\\")
    s.gsub(/\\(?:u([dD][89aAbB][0-9a-fA-F]{2})\\u([dD][c-fC-F][0-9a-fA-F]{2})|u([0-9a-fA-F]{4})|(["\\\/bfnrt]))/) do
      if $1
        [0x10000 + (($1.to_i(16) - 0xd800) << 10) + $2.to_i(16) - 0xdc00].pack("U")
      elsif $3
        cp = $3.to_i(16)
        [(0xd800..0xdfff).cover?(cp) ? 0xfffd : cp].pack("U")
      else
        ESC_MAP[$4]
      end
    end
  end

  def self.parse_val(tokens, i)
    tok = tokens[i]
    raise ParseError unless tok
    b = tok.getbyte(0)
    if b == 34
      [unescape(tok), i + 1]
    elsif b == 123
      h = {}
      i += 1
      return [h, i + 1] if tokens[i] == "}"
      loop do
        k = tokens[i]
        raise ParseError unless k && k.getbyte(0) == 34
        raise ParseError unless tokens[i + 1] == ":"
        v, i = parse_val(tokens, i + 2)
        h[unescape(k)] = v
        sep = tokens[i]
        if sep == ","
          i += 1
          return [h, i + 1] if tokens[i] == "}"
        elsif sep == "}"
          return [h, i + 1]
        else
          raise ParseError
        end
      end
    elsif b == 91
      a = []
      i += 1
      return [a, i + 1] if tokens[i] == "]"
      loop do
        v, i = parse_val(tokens, i)
        a << v
        sep = tokens[i]
        if sep == ","
          i += 1
          return [a, i + 1] if tokens[i] == "]"
        elsif sep == "]"
          return [a, i + 1]
        else
          raise ParseError
        end
      end
    elsif tok == "true"
      [true, i + 1]
    elsif tok == "false"
      [false, i + 1]
    elsif tok == "null"
      [nil, i + 1]
    elsif (b >= 48 && b <= 57) || b == 45
      num = (tok.include?(".") || tok.include?("e") || tok.include?("E")) ? tok.to_f : tok.to_i
      [num, i + 1]
    else
      raise ParseError
    end
  end
end

module LonaJsonPatch
  def decode(str)
    if str.is_a?(String)
      begin
        return LonaFastJson.parse(str)
      rescue Exception
      end
    end
    super(str)
  end

  def next_token(debug = 0)
    loop do
      return self::TOKEN_NONE if @index >= @length
      char = @json[@index, 1]
      return self::TOKEN_NONE if char.nil?
      @index += 1
      case char
      when '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', '-', '.'
        return self::TOKEN_NUMBER
      when '{' then return self::TOKEN_CURLY_OPEN
      when '}' then return self::TOKEN_CURLY_CLOSED
      when '"' then return self::TOKEN_STRING
      when ',' then return self::TOKEN_COMMA
      when '[' then return self::TOKEN_SQUARED_OPEN
      when ']' then return self::TOKEN_SQUARED_CLOSED
      when ':' then return self::TOKEN_COLON
      when ' ', "\n", "\r", "\t", "\uFEFF"
        next
      when '/'
        if @json[@index, 1] == '/'
          while @index < @length && @json[@index, 1] != "\n"
            @index += 1
          end
          next
        end
      end
      @index -= 1
      if @json[@index, 5] == "false"
        @index += 5
        return self::TOKEN_FALSE
      elsif @json[@index, 4] == "true"
        @index += 4
        return self::TOKEN_TRUE
      elsif @json[@index, 4] == "null"
        @index += 4
        return self::TOKEN_NULL
      end
      return self::TOKEN_NONE
    end
  end
end

TracePoint.new(:end) do |tp|
  if tp.self.name == "JSON" && tp.self.respond_to?(:next_token)
    tp.self.singleton_class.prepend(LonaJsonPatch)
    tp.disable
  end
end.enable

# 1. Регистронезависимые пути и слэши для File (фикс PaletteChanger и модов на Android)
module LonaFS
  ORIG_EXIST = File.method(:exist?)
  ORIG_DIR   = File.method(:directory?)
  @cache = {}
  @dir_cache = {}
  @miss_cache = {}

  def self.resolve(path, write_mode = false)
    return path unless path.is_a?(String)
    p = path.tr("\\", "/")
    if write_mode
      @dir_cache.clear
      @miss_cache.clear
    end
    return p if ORIG_EXIST.call(p)
    key = p.downcase
    unless write_mode
      return @cache[key] if @cache[key] && ORIG_EXIST.call(@cache[key])
      return p if @miss_cache[key]
    end

    parts = p.split("/")
    cur = p.start_with?("/") ? "/" : "."
    limit = write_mode ? parts.length - 1 : parts.length
    i = 0
    while i < limit
      seg = parts[i]
      if seg.nil? || seg.empty? || seg == "."
        i += 1
        next
      end
      cand = (cur == "." ? seg : (cur == "/" ? "/#{seg}" : "#{cur}/#{seg}"))
      if ORIG_EXIST.call(cand)
        cur = cand
      elsif ORIG_DIR.call(cur)
        map = @dir_cache[cur]
        unless map
          map = {}
          (Dir.entries(cur) rescue []).each { |e| map[e.downcase] = e }
          @dir_cache[cur] = map
        end
        match = map[seg.downcase]
        unless match
          @miss_cache[key] = true unless write_mode
          return p
        end
        cur = (cur == "." ? match : (cur == "/" ? "/#{match}" : "#{cur}/#{match}"))
      else
        @miss_cache[key] = true unless write_mode
        return p
      end
      i += 1
    end
    if write_mode && !parts.empty?
      last = parts[-1]
      if ORIG_DIR.call(cur) && !ORIG_EXIST.call(File.join(cur, last))
        existing = Dir.children(cur).find { |entry| entry.casecmp?(last) }
        last = existing if existing
      end
      cur = (cur == "." ? last : (cur == "/" ? "/#{last}" : "#{cur}/#{last}"))
    end
    @cache[key] = cur unless write_mode
    cur
  end
end

module LonaFilePatch
  def exist?(path); return true if path.to_s.downcase.include?("f1altenterf12.dll"); super(LonaFS.resolve(path)); end
  alias exists? exist?
  def file?(path); return true if path.to_s.downcase.include?("f1altenterf12.dll"); super(LonaFS.resolve(path)); end
  def directory?(path); super(LonaFS.resolve(path)); end
  def size(path)
    lp = path.to_s.tr("\\", "/").downcase
    return 12558 if lp.end_with?("graphics/pictures/warningeng.png")
    return 11501 if lp.end_with?("graphics/pictures/warningcht.png")
    super(LonaFS.resolve(path))
  end
  def size?(path)
    lp = path.to_s.tr("\\", "/").downcase
    return 12558 if lp.end_with?("graphics/pictures/warningeng.png")
    return 11501 if lp.end_with?("graphics/pictures/warningcht.png")
    super(LonaFS.resolve(path))
  end
  def mtime(path); super(LonaFS.resolve(path)); end
  def stat(path); super(LonaFS.resolve(path)); end
  def read(path, *a, **kw); super(LonaFS.resolve(path), *a, **kw); end
  def binread(path, *a, **kw); super(LonaFS.resolve(path), *a, **kw); end
  def readlines(path, *a, **kw); super(LonaFS.resolve(path), *a, **kw); end
  def open(path, *a, **kw, &blk)
    wm = a[0].is_a?(String) && a[0].match?(/[wa+]/i)
    super(LonaFS.resolve(path, wm), *a, **kw, &blk)
  end
  def new(path, *a, **kw)
    wm = a[0].is_a?(String) && a[0].match?(/[wa+]/i)
    super(LonaFS.resolve(path, wm), *a, **kw)
  end
end
File.singleton_class.prepend(LonaFilePatch)

# 2. Защита от ASCII-8BIT -> UTF-8 в 208_Han_Nama_ErrorLog.rb
Encoding.default_external = Encoding::UTF_8
class IO
  unless method_defined?(:lona_orig_write)
    alias lona_orig_write write
    def write(*args)
      lona_orig_write(*args)
    rescue Encoding::UndefinedConversionError, Encoding::InvalidByteSequenceError
      safe = args.map do |x|
        s = x.to_s.dup.force_encoding(Encoding::UTF_8)
        s.valid_encoding? ? s : s.encode(Encoding::UTF_8, invalid: :replace, undef: :replace, replace: "?")
      end
      lona_orig_write(*safe)
    end
  end
end

# Приведение любых значений (объект/nil) к true/false в сеттерах RGSS3 (фикс Expected bool в mkxp-z)
[
  [Sprite,   [:visible=, :mirror=]],
  [Window,   [:visible=, :active=, :pause=, :arrows_visible=]],
  [Plane,    [:visible=]],
  [Viewport, [:visible=]],
  [Tilemap,  [:visible=]],
  [Font,     [:bold=, :italic=, :outline=, :shadow=]]
].each do |klass, methods|
  methods.each do |m|
    next unless klass.method_defined?(m)
    orig = :"lona_bool_#{m.to_s.delete('=')}"
    next if klass.method_defined?(orig)
    klass.class_eval do
      alias_method orig, m
      define_method(m) { |v| send(orig, !!v) }
    end
  end
end

[:default_bold=, :default_italic=, :default_outline=, :default_shadow=].each do |m|
  next unless Font.respond_to?(m)
  orig = :"lona_bool_#{m.to_s.delete('=')}"
  next if Font.respond_to?(orig)
  Font.singleton_class.class_eval do
    alias_method orig, m
    define_method(m) { |v| send(orig, !!v) }
  end
end

# Фикс Windows CRLF (\r\n) и BOM в файлах локализации Text/ и MailText
module LonaTextCRLF
  def parse(string)
    super(string.to_s.delete("\r").sub(/\A\uFEFF/, ""))
  end

  RUS_FALLBACK = {
    "DataItem:Water/item_name" => "Вода",
    "DataItem:Water/description" => "\\}Вода, просто чистая вода.\\n\\C[6]SHIFT+EXT навык\\C[0]：Плеснуть водой.\\n",
    "DataItem:Beer/item_name" => "Пиво",
    "menu:mod/ModDismatch1" => "НЕСОВПАДЕНИЕ МОДОВ!!",
    "menu:mod/ModDismatch2" => "Возможны вылеты или ошибки."
  }

  def [](key)
    res = super(key)
    if (defined?($lang) && $lang.to_s.upcase == "RUS") && res == key
      fb = RUS_FALLBACK[key]
      return fb if fb
    end
    res
  end
end

class Bitmap
  RUS_DRAW_MAP = {
    "ItemBeer" => "Пиво",
    "DataItem:Water/item_name" => "Вода",
    "menu:mod/ModDismatch1" => "НЕСОВПАДЕНИЕ МОДОВ!!",
    "menu:mod/ModDismatch2" => "Возможны вылеты или ошибки.",
    "!!game_clearn_save_modded!!" => "!!Игра без модов, сейв с модами!!",
    "game_clearn_save_modded" => "Игра без модов, сейв с модами",
    "!!game_modded_save_clearn!!" => "!!Игра с модами, сейв без модов!!",
    "game_modded_save_clearn" => "Игра с модами, сейв без модов",
    "!!both_modded_but_dismatch!!" => "!!Разный набор модов!!",
    "both_modded_but_dismatch" => "Разный набор модов"
  }

  unless method_defined?(:lona_orig_draw_text)
    alias lona_orig_draw_text draw_text
    def draw_text(*args)
      if (defined?($lang) && $lang.to_s.upcase == "RUS")
        idx = args[0].is_a?(Rect) ? 1 : 4
        if args[idx].is_a?(String)
          rep = RUS_DRAW_MAP[args[idx]]
          args[idx] = rep if rep
        end
      end
      lona_orig_draw_text(*args)
    end
  end
end

module LonaMailCRLF
  def decode_text(content, header)
    super(content.to_s.delete("\r").sub(/\A\uFEFF/, ""), header)
  end
end

module LonaItemBeerFix
  def self.apply(dm)
    sc = dm.singleton_class
    return if sc.method_defined?(:lona_orig_load_database)
    sc.send(:alias_method, :lona_orig_load_database, :load_database)
    sc.send(:define_method, :load_database) do
      LONA_MAIN_TP.disable if defined?(LONA_MAIN_TP) && LONA_MAIN_TP.enabled?
      res = lona_orig_load_database
      begin
        if defined?($data_ItemName) && $data_ItemName && $data_ItemName["ItemBeer"]
          beer = $data_ItemName["ItemBeer"]
          beer.instance_variable_set(:@weight, 1.0) if beer.weight.to_f <= 0.0
          beer.instance_variable_set(:@name, "DataItem:Beer/item_name") if beer.name.to_s.empty? || beer.name == "ItemBeer"
          beer.instance_variable_set(:@description, "DataItem:Beer/description") if beer.description.to_s.empty?
        end
      rescue
      end
      res
    end
  end
end

lona_tp_done = {}
LONA_MAIN_TP = TracePoint.new(:end) do |tp|
  n = tp.self.name
  if !lona_tp_done[:text] && n == "Text" && tp.self.method_defined?(:parse)
    tp.self.prepend(LonaTextCRLF)
    lona_tp_done[:text] = true
  elsif !lona_tp_done[:mail] && n == "MailText" && tp.self.method_defined?(:decode_text)
    tp.self.prepend(LonaMailCRLF)
    lona_tp_done[:mail] = true
  elsif !lona_tp_done[:dm] && n == "DataManager" && tp.self.respond_to?(:load_database)
    LonaItemBeerFix.apply(tp.self)
    lona_tp_done[:dm] = true
  elsif !lona_tp_done[:kgl_drm] && n == "LonaRPGRUS_KGL_Patch"
    tp.self.define_singleton_method(:authorized?) { true }
    lona_tp_done[:kgl_drm] = true
  elsif !lona_tp_done[:kgl] && n == "KGL" && defined?(KGLNative) && tp.self.respond_to?(:bgra_to_color)
    tp.self.singleton_class.prepend(LonaKGLNativePrepend)
    lona_tp_done[:kgl] = true
  end
  tp.disable if lona_tp_done.size >= 5
end
LONA_MAIN_TP.enable

# Фоллбэк на VL Gothic для стрелок и спецсимволов (фикс квадратиков □ в тексте)
class Font
  FALLBACK_FONT = "VL Gothic"

  def self.lona_with_fallback(val)
    arr = val.is_a?(Array) ? val.dup : [val]
    arr.map! { |f| f.to_s.downcase.include?("puzzle") ? "Noto Sans CJK TC Black" : f }
    is_kor = ((defined?($lang) && $lang.to_s.upcase == "KOR") rescue false)
    if is_kor
      arr.unshift("NanumGothic", "Noto Sans CJK KR", "Source Han Sans", "Source Han Sans Bold")
    end
    arr << "Source Han Sans" unless arr.include?("Source Han Sans")
    arr << "Source Han Sans Bold" unless arr.include?("Source Han Sans Bold")
    arr << FALLBACK_FONT unless arr.include?(FALLBACK_FONT)
    arr.uniq
  end

  class << self
    unless method_defined?(:lona_orig_default_name=)
      alias lona_orig_default_name= default_name=
      def default_name=(val)
        send(:lona_orig_default_name=, Font.lona_with_fallback(val))
      end
    end
  end

  unless method_defined?(:lona_orig_name=)
    alias lona_orig_name= name=
    def name=(val)
      send(:lona_orig_name=, Font.lona_with_fallback(val))
    end
  end
end

# 1. Реальный счётчик FPS для оверлея MainActivity
module LonaFpsMeter
  RUNTIME_DIR = File.dirname(__FILE__)
  @frames = 0
  @last_t = Process.clock_gettime(Process::CLOCK_MONOTONIC)

  def self.try_patch_screen
    return if @screen_patched
    return unless defined?(Graphics) && Graphics.respond_to?(:fullscreen_mode)
    Graphics.singleton_class.prepend(LonaScreenPrepend) unless Graphics.singleton_class.ancestors.include?(LonaScreenPrepend)
    if defined?($LonaINI) && $LonaINI
      on = ($LonaINI["Screen"]["Fullscreen"].to_i == 1)
      Graphics.apply_android_fullscreen(on)
      Graphics.apply_android_res
      @screen_patched = true
    end
  rescue StandardError, FrozenError
    nil
  end

  def self.tick

    if !@qr_patched && defined?(Scene_MapTitle) && Scene_MapTitle.method_defined?(:start)
      @qr_patched = true
      unless Scene_MapTitle.method_defined?(:lona_orig_title_start_qr)
        Scene_MapTitle.class_eval do
          alias_method :lona_orig_title_start_qr, :start
          define_method(:start) do |*args|
            lona_orig_title_start_qr(*args)
            begin
              native_qr = (File.read("Data/Scripts/Editables/120_Scene_MapTitle.rb").include?("CryptoWallet") rescue false)
              unless native_qr
                qr = "Graphics/System/CryptoWallet.png"
                src = File.join(File.dirname(__FILE__), "CryptoWallet.png")
                if !File.file?(qr) && File.file?(src) && Dir.exist?("Graphics/System")
                  File.binwrite(qr, File.binread(src)) rescue nil
                end
                use = File.file?(qr) ? qr : (File.file?(src) ? src : nil)
                if use
                  @lona_qr_sp = Sprite.new
                  @lona_qr_sp.bitmap = Bitmap.new(use)
                  @lona_qr_sp.z = 500
                  @lona_qr_sp.x = Graphics.width - @lona_qr_sp.bitmap.width - 6
                  @lona_qr_sp.y = Graphics.height - @lona_qr_sp.bitmap.height - 6
                end
              end
            rescue Exception
              nil
            end
          end

          if method_defined?(:terminate) && !method_defined?(:lona_orig_title_term_qr)
            alias_method :lona_orig_title_term_qr, :terminate
            define_method(:terminate) do |*args|
              begin
                if @lona_qr_sp
                  @lona_qr_sp.bitmap.dispose if @lona_qr_sp.bitmap && !@lona_qr_sp.bitmap.disposed?
                  @lona_qr_sp.dispose unless @lona_qr_sp.disposed?
                  @lona_qr_sp = nil
                end
              rescue Exception
                nil
              end
              lona_orig_title_term_qr(*args)
            end
          end
        end
      end
    end

    try_patch_screen unless @screen_patched
    @frames += 1
    now = Process.clock_gettime(Process::CLOCK_MONOTONIC)
    dt = now - @last_t
    if dt >= 0.75
      fps = (@frames / dt).round
      @frames = 0
      @last_t = now
      begin
        File.write(File.join(RUNTIME_DIR, "bs_fps.txt"), fps.to_s)
      rescue
      end
    end
  end
end

class << Graphics
  unless method_defined?(:lona_fps_orig_update)
    alias lona_fps_orig_update update
    def update
      lona_fps_orig_update
      LonaFpsMeter.tick
    end
  end
end

# 2. Посимвольный рендер стрелок и спецсимволов через VL Gothic / Noto Sans CJK (фикс квадратиков □)
class Bitmap
  ARROW_MAP = {
    "\u2B06" => "↑", "\u21D1" => "↑", "\u21E7" => "↑", "\u25B2" => "↑", "\u25B3" => "↑", "\u2BC5" => "↑", "\u{1F811}" => "↑", "\u{1F829}" => "↑",
    "\u2B07" => "↓", "\u21D3" => "↓", "\u21E9" => "↓", "\u25BC" => "↓", "\u25BD" => "↓", "\u2BC6" => "↓", "\u{1F813}" => "↓", "\u{1F82B}" => "↓",
    "\u2B05" => "←", "\u21D0" => "←", "\u21E6" => "←", "\u25C0" => "←", "\u25C4" => "←", "\u25C1" => "←", "\u2BC7" => "←", "\u{1F810}" => "←", "\u{1F828}" => "←",
    "\u27A1" => "→", "\u2B95" => "→", "\u21D2" => "→", "\u21E8" => "→", "\u25B6" => "→", "\u25BA" => "→", "\u25B7" => "→", "\u2BC8" => "→", "\u{1F812}" => "→", "\u{1F82A}" => "→",
    "\uFE0F" => "",  "\uFE0E" => ""
  }
  ARROW_NORM_RE = Regexp.union(ARROW_MAP.keys)
  SPECIAL_GLYPH_RE = /([^\x00-\x7F\u0400-\u04FF«»—–…№]+)/

  def self.lona_arrow_font
    @lona_arrow_font ||= begin
      candidates = [
        "VL Gothic",
        "VL-Gothic-Regular",
        "Noto Sans CJK TC Black",
        "Noto Sans CJK TC Medium",
        "Noto Sans CJK TC",
        "VL PGothic"
      ]
      candidates.find { |f| Font.exist?(f) rescue false } || "VL Gothic"
    end
  end

  unless method_defined?(:lona_arrow_orig_draw_text)
    alias lona_arrow_orig_draw_text draw_text
    def draw_text(*args)
      if args[0].is_a?(Rect)
        r = args[0]
        x, y, w, h = r.x, r.y, r.width, r.height
        str = args[1].to_s
        align = args[2] || 0
      else
        x, y, w, h = args[0], args[1], args[2], args[3]
        str = args[4].to_s
        align = args[5] || 0
      end

      str = str.dup.force_encoding("UTF-8")
      str = str.encode("UTF-8", "UTF-8", invalid: :replace, undef: :replace) unless str.valid_encoding?
      str = str.gsub(ARROW_NORM_RE, ARROW_MAP)

      return lona_arrow_orig_draw_text(x, y, w, h, str, align) unless str.match?(SPECIAL_GLYPH_RE)

      arrow_font = Bitmap.lona_arrow_font
      orig_font = self.font.name
      begin
        unless str.match?(/[а-яА-ЯёЁ]/)
          self.font.name = arrow_font
          return lona_arrow_orig_draw_text(x, y, w, h, str, align)
        end

        parts = str.split(SPECIAL_GLYPH_RE).reject(&:empty?)
        widths = parts.map do |part|
          self.font.name = part.match?(SPECIAL_GLYPH_RE) ? arrow_font : orig_font
          text_size(part).width
        end
        total_w = widths.sum
        cur_x = case align
                when 1 then x + (w - total_w) / 2
                when 2 then x + (w - total_w)
                else x
                end
        parts.each_with_index do |part, idx|
          self.font.name = part.match?(SPECIAL_GLYPH_RE) ? arrow_font : orig_font
          cw = widths[idx]
          lona_arrow_orig_draw_text(cur_x, y, cw + 8, h, part, 0)
          cur_x += cw
        end
      ensure
        self.font.name = orig_font
      end
    end
  end
end


# 3. Перевод недостающих пунктов меню настроек + безопасная загрузка модов
module LonaOptionsTranslator
  RU_MAP = {
    "menu:system/screen_size"      => "Размер экрана",
    "menu:system/screen_scale"     => "Масштаб экрана",
    "GamePlay"                     => "Геймплей",
    "oev_OutDress_always_parallel" => "Параллельная одежда",
    "hom_EffectWet_when_lust"      => "Эффект влажности",
    "GameOptions"                  => "Интерфейс",
    "ui_opt_warping"               => "Зацикливание курсора",
    "ui_opt_warping_mouse_off"     => "Без цикла при мыши",
    "CACHE"                        => "Кэширование",
    "PrecacheLonaPoseBitmaps"      => "Кэш поз Лоны",
    "PrecacheLonaChcgBitmaps"      => "Кэш CHCG Лоны",
    "PrecacheLonaAllBitmaps"       => "Кэш всех спрайтов Лоны",
    "PrecacheNpcPrtBitmaps"        => "Кэш портретов NPC",
    "DisablePartsClear"            => "Не очищать части тела",
    "DisableChsMaterialClear"      => "Не очищать материалы CHS",
    "DisableChsDataCacheClear"     => "Не очищать кэш CHS",
    "DEBUG"                        => "Отладка",
    "CHK_POSE_BITMAP"              => "Проверка спрайтов поз",
    "CHK_NAME_ORDER"               => "Проверка порядка имён"
  }

  EN_MAP = {
    "menu:system/screen_size"  => "Screen Size",
    "menu:system/screen_scale" => "Screen Scale"
  }

  def self.translate_label(name)
    s = name.to_s
    is_ru = ((defined?($lang) && $lang.to_s.upcase == "RUS") || (defined?($LonaINI) && $LonaINI["LonaRPG"]["Language"].to_s.upcase == "RUS") rescue false)
    if is_ru
      return RU_MAP[s] if RU_MAP.key?(s)
      return "Масштаб экрана (Alpha)" if s.include?("menu:system/screen_scale")
    else
      return EN_MAP[s] if EN_MAP.key?(s)
      return "Screen Scale (Alpha)" if s.include?("menu:system/screen_scale")
    end
    name
  end
end





module LonaPngWriter
  def self.chunk(type, data)
    [data.bytesize].pack("N") + type + data + [Zlib.crc32(type + data)].pack("N")
  end

  def self.export_bitmap(bmp, path)
    return false unless bmp && !bmp.disposed?
    dir = File.dirname(path)
    Dir.mkdir(dir) unless dir.empty? || Dir.exist?(dir)
    w = bmp.width
    h = bmp.height
    return false if w <= 0 || h <= 0

    raw = String.new
    if bmp.respond_to?(:raw_data)
      rgba = bmp.raw_data
      stride = w * 4
      h.times do |y|
        raw << "\x00"
        raw << rgba.byteslice(y * stride, stride)
      end
    else
      h.times do |y|
        raw << "\x00"
        row = []
        w.times do |x|
          c = bmp.get_pixel(x, y)
          row << c.red.to_i << c.green.to_i << c.blue.to_i << c.alpha.to_i
        end
        raw << row.pack("C*")
      end
    end

    ihdr = [w, h, 8, 6, 0, 0, 0].pack("N2C5")
    idat = Zlib::Deflate.deflate(raw, Zlib::BEST_SPEED)
    png = "\x89PNG\r\n\x1A\n".b + chunk("IHDR", ihdr) + chunk("IDAT", idat) + chunk("IEND", "")
    File.open(path, "wb") { |f| f.write(png) }
    System.reload_cache if defined?(System) && System.respond_to?(:reload_cache)
    true
  rescue Exception
    false
  end
end


module LonaOptionsPrepend
  def buildOptions(sym, name, *rest)
    super(sym, LonaOptionsTranslator.translate_label(name), *rest)
  end
end

module LonaModPrepend
  def load_scripts(*args)
    super(*args)
  rescue Exception => e
    msg = "[#{@id || @name}] #{e.class}: #{e.message}"
    self.error = msg rescue (@error = msg; @enabled = false)
    @loaded = false
    false
  end
end

module LonaDataManagerPrepend
  def make_save_screenshot(index)
    path = make_filename_screenshot(index)
    bmp = Bitmap.new(264, 160)
    begin
      bg = (defined?(SceneManager) && SceneManager.respond_to?(:background_bitmap)) ? SceneManager.background_bitmap : nil
      if bg && !bg.disposed?
        xo = [0, (bg.width - bmp.width) / 2].max
        yo = [0, (bg.height - bmp.height) / 2].max
        bmp.blt(0, 0, bg, Rect.new(xo, yo, bmp.width, bmp.height))
      else
        snap = Graphics.snap_to_bitmap rescue nil
        if snap && !snap.disposed?
          xo = [0, (snap.width - bmp.width) / 2].max
          yo = [0, (snap.height - bmp.height) / 2].max
          bmp.blt(0, 0, snap, Rect.new(xo, yo, bmp.width, bmp.height))
          snap.dispose rescue nil
        end
      end
      ok = LonaPngWriter.export_bitmap(bmp, path)
      unless ok
        bmp.export(path) rescue nil
      end
    ensure
      bmp.dispose rescue nil
    end
    System.reload_cache if defined?(System) && System.respond_to?(:reload_cache)
  rescue Exception
    super(index) rescue nil
    System.reload_cache if defined?(System) && System.respond_to?(:reload_cache)
  end
end

module LonaCachePrepend
  def savefile_bitmap(path)
    begin
      super(path)
    rescue Exception
      System.reload_cache if defined?(System) && System.respond_to?(:reload_cache)
      @cache_savefile_bitmap.delete(path) if @cache_savefile_bitmap
      begin
        super(path)
      rescue Exception
        begin
          Bitmap.new("Graphics/System/SaveNotFound.png")
        rescue Exception
          Bitmap.new(1, 1)
        end
      end
    end
  end
end


module LonaModManagerPrepend
  def lona_sort_load_order!
    return unless @mods && @load_order
    # Respect the launcher's positive LoadOrder. Dependencies still take precedence.
    priorities = {}
    ini = "UserData/GameMods.ini"
    if File.file?(ini)
      section = nil
      File.readlines(ini, encoding: "bom|utf-8").each do |line|
        case line.strip
        when /\A\[(.+)\]\z/ then section = $1.strip.downcase
        when /\ALoadOrder\s*=\s*(\d+)\z/i
          priorities[section] = $1.to_i if section && $1.to_i > 0
        end
      end
    end
    base = @load_order.sort_by do |m|
      folder = File.basename(m.path.to_s.tr("\\", "/")).downcase
      [priorities.fetch(folder, Float::INFINITY), folder]
    end
    ordered = []
    visited = {}
    visiting = {}

    visit = lambda do |mod|
      return if visited[mod] || visiting[mod]
      visiting[mod] = true
      # 1) Зависимости из requires должны грузиться ДО текущего мода
      if mod.respond_to?(:requires) && mod.requires.is_a?(Hash)
        mod.requires.each_key do |req_id|
          next if req_id.to_s == "LonaRPG"
          dep = @mods[req_id] || @mods.values.find { |x| x.id.to_s.downcase == req_id.to_s.downcase }
          visit.call(dep) if dep && dep.enabled
        end
      end
      # 2) Моды, у которых в before указан текущий мод, тоже грузятся ДО него
      base.each do |other|
        next unless other.enabled && other.respond_to?(:before) && other.before.is_a?(Array)
        if other.before.include?(mod.id)
          visit.call(other)
        end
      end
      visiting.delete(mod)
      visited[mod] = true
      ordered << mod
    end

    base.each { |m| visit.call(m) }
    @load_order = ordered
  rescue Exception
    nil
  end

  def preload_mods(*args)
    lona_sort_load_order!
    super(*args)
  end

  def load_mods(*args)
    lona_sort_load_order!
    super(*args)
  end
end

# Сортировка Dir.glob / Dir[] по алфавиту (как на Windows), чтобы скрипты внутри модов грузились в нужном порядке
module LonaDirSortPrepend
  def glob(*args, **kwargs, &block)
    res = super(*args, **kwargs, &nil)
    res.sort_by! { |s| s.to_s.downcase } if res.is_a?(Array)
    if block
      res.each(&block) if res.is_a?(Array)
      nil
    else
      res
    end
  end

  def [](*args, **kwargs)
    res = kwargs.empty? ? super(*args) : super(*args, **kwargs)
    res.sort_by! { |s| s.to_s.downcase } if res.is_a?(Array)
    res
  end
end
Dir.singleton_class.prepend(LonaDirSortPrepend) if defined?(Dir) && !Dir.singleton_class.ancestors.include?(LonaDirSortPrepend)


# Живое управление полным экраном, сглаживанием и разрешением из меню настроек LonaRPG
module LonaScreenPrepend
  ANDROID_RES_LIST = [
    [640, 360],
    [1280, 720],
    [1920, 1080],
    [2560, 1440]
  ]

  def android_res_index
    if @android_res_idx.nil?
      raw_idx = (defined?($LonaINI) && $LonaINI && $LonaINI["Screen"]) ? $LonaINI["Screen"]["AndroidResIdx"] : nil
      saved = (raw_idx.nil? || raw_idx.to_s.strip.empty?) ? 2 : raw_idx.to_i
      @android_res_idx = saved.clamp(0, ANDROID_RES_LIST.length - 1)
    end
    @android_res_idx
  end

  def apply_android_fullscreen(on)
    if Graphics.respond_to?(:fixed_aspect_ratio=)
      Graphics.fixed_aspect_ratio = !on
    end
  rescue Exception
    nil
  end

  def apply_android_res
    idx = android_res_index
    if Graphics.respond_to?(:smooth_scaling=)
      # 640x360 -> чёткие пиксели, 1280x720 / 1920x1080 / 2560x1440 -> сглаженный апскейл
      Graphics.smooth_scaling = (idx >= 1)
    end
    if defined?($LonaINI) && $LonaINI
      $LonaINI["Screen"]["AndroidResIdx"] = idx
      $LonaINI.save rescue nil
    end
  rescue Exception
    nil
  end

  def fullscreen_mode(*args)
    res = super(*args)
    apply_android_fullscreen(true)
    res
  rescue Exception
    apply_android_fullscreen(true)
  end

  def windowed_mode(*args)
    res = super(*args)
    apply_android_fullscreen(false)
    res
  rescue Exception
    apply_android_fullscreen(false)
  end

  def load_fullscreen_settings(*args)
    res = super(*args)
    on = (defined?($LonaINI) && $LonaINI && $LonaINI["Screen"]["Fullscreen"].to_i == 1)
    apply_android_fullscreen(on)
    apply_android_res
    res
  rescue Exception
    nil
  end

  def toggle_ratio(val = 1)
    @android_res_idx = (android_res_index + val.to_i) % ANDROID_RES_LIST.length
    apply_android_res
    @android_res_idx + 1
  rescue Exception
    1
  end

  def getScaleTextHalf
    w, h = ANDROID_RES_LIST[android_res_index]
    "#{w}x#{h}"
  rescue Exception
    "1920x1080"
  end

  def getScaleTextFull
    getScaleTextHalf
  end
end


# Подмена QR-кодов на главном экране и добавление автора Android-порта в титры
begin
  src_qr = File.join(File.dirname(__FILE__), "CryptoWallet.png")
  dst_qr = "Graphics/System/CryptoWallet.png"
  if File.file?(src_qr) && Dir.exist?("Graphics/System")
    File.binwrite(dst_qr, File.binread(src_qr))
  end
rescue Exception
  nil
end

begin
  cred_path = "Text/Credits.txt"
  if File.file?(cred_path)
    txt = File.read(cred_path, encoding: "UTF-8")
    unless txt.include?("EgaLadoshka")
      txt = txt.gsub(/\n\{ANDROID PORT.*?(?=\n\{|\z)/m, "")
      inject = "\\{\\{\\{\\{\\{\\{LonaRPG\n\n\\{ANDROID PORT\n\\}Gerceg (@gpvkr)\nTester: Мамин⸙ Шнырь (@EgaLadoshka)"
      if txt.include?("\\{\\{\\{\\{\\{\\{LonaRPG")
        txt = txt.sub("\\{\\{\\{\\{\\{\\{LonaRPG", inject)
      else
        txt = txt.sub("[credits]", "[credits]\n\n\\{ANDROID PORT\n\\}Gerceg (@gpvkr)\nTester: Мамин⸙ Шнырь (@EgaLadoshka)")
      end
      File.write(cred_path, txt, encoding: "UTF-8")
    end
  end
rescue Exception
  nil
end

module LonaChoiceListPrepend
  def draw_item(index)
    return if @initialized && index == self.index
    super(index)
  end

  def draw_selected_item(*args)
    clear_item(self.index) if respond_to?(:clear_item) && self.index && self.index >= 0
    super(*args)
  end
end

module LonaSceneMenuPrepend
  def update_input(*args)
    if defined?(Mouse) && Mouse.respond_to?(:enable?) && Mouse.enable?
      if Input.repeat?(:UP) || Input.repeat?(:DOWN) || Input.dir4 > 0
        Mouse.ForceIdle if Mouse.respond_to?(:ForceIdle)
      end
    end
    super(*args)
  end
end

module LonaSafeHooks
  @mod_patched = false
  @mm_patched = false
  @opt_patched = false
  @save_patched = false
  @choice_patched = false
  @menu_patched = false

  def self.all_done?
    @mod_patched && @mm_patched && @opt_patched && @save_patched && @choice_patched && @menu_patched
  end

  def self.safe_class?(obj)
    return false unless obj.is_a?(Class) || obj.is_a?(Module)
    return false if obj.frozen?
    return false if obj == NilClass || obj == TrueClass || obj == FalseClass
    true
  rescue StandardError, FrozenError
    false
  end

  def self.try_patch_mod
    return if @mod_patched
    return unless Object.const_defined?(:Mod)
    mod_cls = Object.const_get(:Mod)
    return unless safe_class?(mod_cls)
    return unless mod_cls.method_defined?(:load_scripts) || mod_cls.private_method_defined?(:load_scripts)
    mod_cls.prepend(LonaModPrepend) unless mod_cls.ancestors.include?(LonaModPrepend)
    @mod_patched = true
  rescue StandardError, FrozenError
    nil
  end

  def self.try_patch_mod_manager
    return if @mm_patched
    return unless Object.const_defined?(:ModManager)
    mm_cls = Object.const_get(:ModManager)
    return unless safe_class?(mm_cls)
    return unless mm_cls.method_defined?(:load_mods)
    mm_cls.prepend(LonaModManagerPrepend) unless mm_cls.ancestors.include?(LonaModManagerPrepend)
    @mm_patched = true
  rescue StandardError, FrozenError
    nil
  end

  def self.try_patch_options
    return if @opt_patched
    return unless Object.const_defined?(:OptionMenu)
    opt_cls = Object.const_get(:OptionMenu)
    return unless safe_class?(opt_cls)
    return unless opt_cls.method_defined?(:buildOptions) || opt_cls.private_method_defined?(:buildOptions)
    opt_cls.prepend(LonaOptionsPrepend) unless opt_cls.ancestors.include?(LonaOptionsPrepend)
    @opt_patched = true
  rescue StandardError, FrozenError
    nil
  end

  def self.try_patch_saves
    return if @save_patched
    return unless Object.const_defined?(:DataManager) && Object.const_defined?(:Cache)
    dm = Object.const_get(:DataManager)
    cc = Object.const_get(:Cache)
    return unless dm.respond_to?(:make_save_screenshot) && cc.respond_to?(:savefile_bitmap)
    dm.singleton_class.prepend(LonaDataManagerPrepend) unless dm.singleton_class.ancestors.include?(LonaDataManagerPrepend)
    cc.singleton_class.prepend(LonaCachePrepend) unless cc.singleton_class.ancestors.include?(LonaCachePrepend)
    @save_patched = true
  rescue StandardError, FrozenError
    nil
  end

  def self.try_patch_choice_list
    return if @choice_patched
    return unless Object.const_defined?(:Window_ChoiceList)
    cls = Object.const_get(:Window_ChoiceList)
    return unless safe_class?(cls)
    return unless cls.method_defined?(:draw_selected_item)
    cls.prepend(LonaChoiceListPrepend) unless cls.ancestors.include?(LonaChoiceListPrepend)
    @choice_patched = true
  rescue StandardError, FrozenError
    nil
  end

  def self.try_patch_menu
    return if @menu_patched
    return unless Object.const_defined?(:Scene_Menu)
    cls = Object.const_get(:Scene_Menu)
    return unless safe_class?(cls)
    return unless cls.method_defined?(:update_input)
    cls.prepend(LonaSceneMenuPrepend) unless cls.ancestors.include?(LonaSceneMenuPrepend)
    @menu_patched = true
  rescue StandardError, FrozenError
    nil
  end

  def self.tick
    try_patch_mod unless @mod_patched
    try_patch_mod_manager unless @mm_patched
    try_patch_options unless @opt_patched
    try_patch_saves unless @save_patched
    try_patch_choice_list unless @choice_patched
    try_patch_menu unless @menu_patched
  end
end

# 1) Ранний перехват через Kernel#sleep (вызывается внутри ModManager#initialize ДО load_mods)
module LonaSleepPrepend
  def sleep(*args)
    LonaSafeHooks.tick unless LonaSafeHooks.all_done?
    super(*args)
  end
end
Kernel.prepend(LonaSleepPrepend) if defined?(Kernel)

# 2) Хук через rgss_main (когда все скрипты загружены)
module LonaRgssMainPrepend
  def rgss_main(&block)
    # LONA_TITLE_HALLOWEEN_FIX_V2
    begin
      fill_maps = proc do
        if defined?($data_tag_maps) && $data_tag_maps.is_a?(Hash)
          fb = $data_tag_maps["TitleMarket"] ||
               $data_tag_maps.find { |k, v| k.to_s.start_with?("Title") && v.is_a?(Array) && !v.empty? }&.last ||
               $data_tag_maps.values.find { |v| v.is_a?(Array) && !v.empty? }
          if fb
            %w[TitleHalloween TitleMarketDed Title666 TitleHiveBattle].each do |tag|
              $data_tag_maps[tag] = fb if !$data_tag_maps[tag].is_a?(Array) || $data_tag_maps[tag].empty?
            end
          end
        end
      end

      if defined?(Scene_Base) && !Scene_Base.method_defined?(:lona_orig_main_titlefix)
        Scene_Base.class_eval do
          alias_method :lona_orig_main_titlefix, :main
          define_method(:main) do
            fill_maps.call
            lona_orig_main_titlefix
          end
        end
      end

      if defined?(DataManager) && DataManager.respond_to?(:setup_roleplay_new_game) && !DataManager.respond_to?(:lona_orig_setup_rp)
        DataManager.singleton_class.class_eval do
          alias_method :lona_orig_setup_rp, :setup_roleplay_new_game
          define_method(:setup_roleplay_new_game) do |*args|
            res = lona_orig_setup_rp(*args)
            fill_maps.call
            res
          end
        end
      end
    rescue Exception
      nil
    end
    LonaSafeHooks.tick
    super(&block)
  end
end
Kernel.prepend(LonaRgssMainPrepend) if defined?(Kernel) && (Kernel.method_defined?(:rgss_main) || Kernel.private_method_defined?(:rgss_main))

# 3) Страховка через Graphics.singleton_class
module LonaGraphicsPrepend
  def update(*args, &block)
    LonaSafeHooks.tick unless LonaSafeHooks.all_done?
    super(*args, &block)
  end
end
Graphics.singleton_class.prepend(LonaGraphicsPrepend) if defined?(Graphics) && Graphics.respond_to?(:update)

LonaSafeHooks.tick



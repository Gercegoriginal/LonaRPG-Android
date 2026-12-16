# Run from the repository root with Ruby 3.1. No game files needed.
require 'zlib'
require 'tmpdir'
require 'json'
root = File.expand_path('app/src/main/assets/patches')
module Input
  def self.press?(s); false; end
  def self.update; end
  def self.pressex?(s); [:Z,:LSHIFT].include?(s); end
  module Controller
    def self.connected?; true; end
    def self.pressex?(s); s == :A; end
    def self.raw_axes; [24575,-32768,-16384,10000,32767,0].map{|i| i / 32767.0}; end
    def self.axes_trigger; raw_axes.last(2); end
  end
end
module Graphics
  def self.frame_count; 42; end
  def self.update; end
  class << self; attr_accessor :smooth_scaling, :fixed_aspect_ratio; end
end
class Bitmap
  def dispose; end
  def draw_text(*args); end
end
class Sprite; end
class Window; end
class Viewport; end
class Plane; end
class Tilemap; end
class Font
  class << self; attr_accessor :default_name; end
  attr_accessor :name
end
class Mod; def load_scripts; end; end
class ModManager
  def initialize(order)
    @load_order=order
    @mods=order.to_h{|x| [x.id,x]}
  end
  def load_mods; @load_order.map(&:id); end
end
class OptionMenu; def buildOptions(*a); end; end
module DataManager; def self.make_save_screenshot(id); end; end
module Cache; def self.savefile_bitmap(path); end; end
class Window_ChoiceList; def draw_selected_item; end; end
class Scene_Menu; def update_input; end; end
class Scene_MapTitle; def start; end; end
def check(label, expected)
  observed=yield
  ok=expected==observed
  puts "#{ok ? 'OK' : 'FAIL'} #{label} got=#{observed.inspect}#{ok ? '' : ' expected='+expected.inspect}"
  $errors += 1 unless ok
rescue StandardError => e
  $errors+=1
  puts "FAIL #{label} #{e.class} #{e.message}"
end
$errors=0
Dir.mktmpdir do |tmp|
  Dir.chdir(tmp) do
    File.write('Game.ini',"[Game]\nTitle=LonaRPG\n")
    load File.join(root,'win32api.rb')
    read_title=lambda do
      buf="\0".b*64
      n=Win32API.new('kernel32','GetPrivateProfileStringA').call('Game','Title','',buf,64,'Game.ini')
      buf.byteslice(0,n)
    end
    check('INI standalone','LonaRPG',&read_title)
    load File.join(root,'lona_patch.rb')
    check('INI after both preloads','LonaRPG',&read_title)
    File.write('Game.ini',"\uFEFF[Game]\nTitle=Игра\n")
    check('INI refresh, BOM and UTF-8','Игра'.b,&read_title)
    File.write('Game.ini',"[Game]\nTitle=LonaRPG\n")
    check('INI refresh after edit','LonaRPG',&read_title)
    buf=''.b
    check('XInput connected',0){LonaXInput.get_state(0,buf)}
    check('XInput no second controller',1167){LonaXInput.get_state(1,buf)}
    check('packet bytes',16){buf.bytesize}
    packet=buf.unpack('LSCCssss')
    check('sticks XY with inverted Y',[24575,32767,-16384,-10000]){packet.last(4)}
    check('A button',4096){packet[1] & 4096}
    check('DPad from left stick',9){packet[1] & 15}
    check('triggers',[255,0]){packet[2,2]}
    ptr=DL::CPtr.new(DL.malloc(256))
    LonaOrigInput.fill_keyboard_state(ptr)
    check('Z Shift keyboard',[128,128]){[ptr[90],ptr[16]]}
    check('JSON Cyrillic',{'a'=>[1,true,nil,'я']}){LonaFastJson.parse('{"a":[1,true,null,"я"]}')}
    check('JSON supplementary character','🎮'){LonaFastJson.parse('"\uD83C\uDFAE"')}
    check('JSON comments',[1,2]){LonaFastJson.parse('[1, /* xx */ 2,]')}
    $lang='RUS'
    check('RU menu','Размер экрана'){LonaOptionsTranslator.translate_label('menu:system/screen_size')}
    $lang='KOR'
    check('KR font','NanumGothic'){Font.lona_with_fallback('Arial').first}
    ColorBitmap=Struct.new(:width,:height,:raw_data) do
      def disposed?; false; end
    end
    rgba=[10,20,255,255,190,20,0,200].pack('C*')
    check('PNG writer',true){LonaPngWriter.export_bitmap(ColorBitmap.new(2,1,rgba),'UserData/Save01.png')}
    check('PNG pixel roundtrip',"\x00".b+rgba) do
      png=File.binread('UserData/Save01.png')
      Zlib::Inflate.inflate(png[41,png[33,4].unpack1('N')])
    end
    check('find differing case',true){File.file?('userdata\\SAVE01.PNG')}
    check('overwrite differing case',1) do
      File.open('userdata/save01.png','wb'){|f| f.write('new')}
      Dir.children('UserData').length
    end
    TestMod=Struct.new(:id,:path,:requires,:before,:enabled)
    a=TestMod.new('a','_Mods/alpha',{},[],true)
    z=TestMod.new('z','_Mods/zulu',{},[],true)
    File.write("UserData/GameMods.ini", "[zulu]\nLoadOrder = 1\n[alpha]\nLoadOrder = 2\n")
    check('preserve manual order',['z','a']){ModManager.new([z,a]).load_mods}
    File.write("UserData/GameMods.ini", "[alpha]\nLoadOrder = 1\n[zulu]\nLoadOrder = 2\n")
    a.requires={'z'=>1}
    check('dependency first',['z','a']){ModManager.new([a,z]).load_mods}
    File.write('a.rb','')
    File.write('B.rb','')
    check('glob array',['a.rb','B.rb']){Dir.glob('*.rb')}
    check('glob block',['a.rb','B.rb']){arr=[]; Dir.glob('*.rb'){|s|arr << s}; arr}
    Graphics.update
    check('finish hook installation',true){LonaSafeHooks.all_done?}
  end
end
exit($errors==0 ? 0 : 1)

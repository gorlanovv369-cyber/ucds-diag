from kivy.app import App
from kivy.uix.boxlayout import BoxLayout
from kivy.uix.button import Button
from kivy.uix.label import Label
from kivy.uix.scrollview import ScrollView
from kivy.utils import platform

UCDS_VID = 0x0483  # 1155
UCDS_PID = 0x1234  # 4660


class UCDSApp(App):
    def build(self):
        root = BoxLayout(orientation="vertical", padding=15, spacing=10)

        self.btn_scan = Button(
            text="Найти и подключить UCDS",
            size_hint_y=None,
            height=120,
            font_size="18sp",
        )
        self.btn_scan.bind(on_press=self.scan_usb)
        root.add_widget(self.btn_scan)

        scroll = ScrollView()
        self.log_label = Label(
            text="Подключи адаптер UCDS через OTG и нажми кнопку.\n",
            size_hint_y=None,
            halign="left",
            valign="top",
            font_size="15sp",
        )
        self.log_label.bind(
            width=lambda *x: setattr(self.log_label, "text_size", (self.log_label.width, None)),
            texture_size=lambda *x: setattr(self.log_label, "height", self.log_label.texture_size[1]),
        )
        scroll.add_widget(self.log_label)
        root.add_widget(scroll)
        return root

    def log(self, msg):
        self.log_label.text += msg + "\n"

    def scan_usb(self, instance):
        self.log_label.text = "--- Сканирование USB ---\n"
        if platform != "android":
            self.log("Запущено не на Android.")
            return

        try:
            from usb4a import usb
        except Exception as e:
            self.log(f"Ошибка импорта usb4a: {e}")
            return

        devices = usb.get_usb_device_list()
        if not devices:
            self.log("USB-устройства не найдены. Проверь OTG-переходник и питание.")
            return

        found = None
        for dev in devices:
            vid = dev.getVendorId()
            pid = dev.getProductId()
            self.log(f"Найдено: {dev.getDeviceName()} | VID={hex(vid)} PID={hex(pid)}")
            if vid == UCDS_VID and pid == UCDS_PID:
                found = dev

        if not found:
            self.log("Адаптер UCDS (0x0483:0x1234) не найден среди подключённых.")
            return

        if not usb.has_usb_permission(found):
            self.log("Запрашиваю разрешение Android на доступ к USB...")
            usb.request_usb_permission(found)
            self.log("Подтверди доступ во всплывающем окне и нажми кнопку ещё раз.")
            return

        self.log("Доступ к UCDS получен! Открываю соединение...")
        conn = usb.open_usb_device(found)
        if not conn:
            self.log("Не удалось открыть USB-соединение.")
            return

        self.log(f"Соединение открыто! Интерфейсов: {found.getInterfaceCount()}")
        for i in range(found.getInterfaceCount()):
            iface = found.getInterface(i)
            self.log(
                f"  Интерфейс #{i}: class={iface.getInterfaceClass()}, "
                f"endpoints={iface.getEndpointCount()}"
            )
            for j in range(iface.getEndpointCount()):
                ep = iface.getEndpoint(j)
                self.log(
                    f"    EP #{j}: addr={hex(ep.getAddress())}, "
                    f"type={ep.getType()}, dir={ep.getDirection()}"
                )
        conn.close()
        self.log("Тест завершён успешно.")


if __name__ == "__main__":
    UCDSApp().run()

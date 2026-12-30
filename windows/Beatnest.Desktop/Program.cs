using System;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;

namespace Beatnest.Desktop;

internal static class Program
{
    private static Mutex? _instanceMutex;
    internal static readonly int WM_SHOW_BEATNEST = NativeMethods.RegisterWindowMessage("BEATNEST_DESKTOP_SHOW_WINDOW");

    [STAThread]
    private static void Main()
    {
        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);

        _instanceMutex = new Mutex(true, "Beatnest_Desktop_SingleInstance_Mutex", out bool createdNew);
        if (!createdNew)
        {
            NativeMethods.PostMessage(NativeMethods.HWND_BROADCAST, WM_SHOW_BEATNEST, IntPtr.Zero, IntPtr.Zero);
            return;
        }

        try
        {
            Application.Run(new MainForm());
        }
        finally
        {
            GC.KeepAlive(_instanceMutex);
        }
    }
}

internal static class NativeMethods
{
    internal static readonly IntPtr HWND_BROADCAST = new IntPtr(0xffff);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    internal static extern int RegisterWindowMessage(string lpString);

    [DllImport("user32.dll")]
    internal static extern bool PostMessage(IntPtr hWnd, int msg, IntPtr wParam, IntPtr lParam);

    [DllImport("dwmapi.dll")]
    internal static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int attrValue, int attrSize);
}

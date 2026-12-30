using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Reflection;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace Beatnest.Desktop;

public sealed class MainForm : Form
{
    private const string AppHost = "anshu80mishra-a11y.github.io";
    private const string AppUrl = "https://" + AppHost + "/Beatnest/";

    private readonly WebView2 _webView;
    private readonly NotifyIcon _trayIcon;
    private readonly byte[] _htmlBytes;
    private bool _exiting = false;

    public MainForm()
    {
        Text = "BEATNEST — ColorOS Glass Edition";
        Width = 980;
        Height = 820;
        MinimumSize = new Size(440, 620);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = Color.FromArgb(9, 11, 20);

        Icon? appIcon = null;
        try
        {
            string exePath = Environment.ProcessPath ?? Application.ExecutablePath;
            if (!string.IsNullOrEmpty(exePath))
            {
                appIcon = Icon.ExtractAssociatedIcon(exePath);
            }
        }
        catch
        {
        }

        if (appIcon != null)
        {
            Icon = appIcon;
        }

        _htmlBytes = LoadEmbeddedHtml();

        _webView = new WebView2
        {
            Dock = DockStyle.Fill,
            DefaultBackgroundColor = Color.FromArgb(9, 11, 20)
        };
        Controls.Add(_webView);

        _trayIcon = BuildTrayIcon(appIcon ?? SystemIcons.Application);

        HandleCreated += (_, _) => ApplyDarkTitleBar();
        Load += async (_, _) => await InitializeWebViewAsync();
        FormClosing += OnMainFormClosing;
    }

    private static byte[] LoadEmbeddedHtml()
    {
        Assembly asm = Assembly.GetExecutingAssembly();
        using Stream? s = asm.GetManifestResourceStream("Beatnest.index.html");
        if (s == null)
        {
            return Array.Empty<byte>();
        }
        using MemoryStream ms = new MemoryStream();
        s.CopyTo(ms);
        return ms.ToArray();
    }

    private void ApplyDarkTitleBar()
    {
        try
        {
            int useDark = 1;
            NativeMethods.DwmSetWindowAttribute(Handle, 20, ref useDark, sizeof(int));
            int captionColor = 0x00140B09; // #090B14 in COLORREF (0x00BBGGRR)
            NativeMethods.DwmSetWindowAttribute(Handle, 35, ref captionColor, sizeof(int));
        }
        catch
        {
        }
    }

    private NotifyIcon BuildTrayIcon(Icon icon)
    {
        ContextMenuStrip menu = new ContextMenuStrip();
        menu.Items.Add("Open BEATNEST", null, (_, _) => RestoreWindow());
        menu.Items.Add("Hide to Tray", null, (_, _) => HideToTray());
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Play / Pause", null, (_, _) => RunPlayerScript("toggle"));
        menu.Items.Add("Next Track", null, (_, _) => RunPlayerScript("next"));
        menu.Items.Add("Previous Track", null, (_, _) => RunPlayerScript("prev"));
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Exit BEATNEST", null, (_, _) =>
        {
            _exiting = true;
            Close();
        });

        NotifyIcon tray = new NotifyIcon
        {
            Icon = icon,
            Text = "BEATNEST — ColorOS Glass",
            ContextMenuStrip = menu,
            Visible = true
        };
        tray.DoubleClick += (_, _) =>
        {
            if (Visible && WindowState != FormWindowState.Minimized)
            {
                HideToTray();
            }
            else
            {
                RestoreWindow();
            }
        };
        return tray;
    }

    private void RestoreWindow()
    {
        Visible = true;
        ShowInTaskbar = true;
        if (WindowState == FormWindowState.Minimized)
        {
            WindowState = FormWindowState.Normal;
        }
        Activate();
    }

    private void HideToTray()
    {
        Visible = false;
        ShowInTaskbar = false;
    }

    private async Task InitializeWebViewAsync()
    {
        try
        {
            string userData = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "Beatnest",
                "WebView2"
            );
            Directory.CreateDirectory(userData);

            CoreWebView2EnvironmentOptions opts = new CoreWebView2EnvironmentOptions(
                additionalBrowserArguments: "--autoplay-policy=no-user-gesture-required"
            );
            CoreWebView2Environment env = await CoreWebView2Environment.CreateAsync(null, userData, opts);
            await _webView.EnsureCoreWebView2Async(env);

            CoreWebView2 core = _webView.CoreWebView2;
            core.Settings.IsStatusBarEnabled = false;
            core.Settings.AreDefaultContextMenusEnabled = true;
            core.Settings.IsZoomControlEnabled = false;
            core.Settings.AreDevToolsEnabled = false;

            if (_htmlBytes.Length > 0)
            {
                core.AddWebResourceRequestedFilter(
                    "https://" + AppHost + "/Beatnest*",
                    CoreWebView2WebResourceContext.Document
                );
                core.WebResourceRequested += (_, e) =>
                {
                    if (!Uri.TryCreate(e.Request.Uri, UriKind.Absolute, out Uri? uri))
                    {
                        return;
                    }
                    if (!string.Equals(uri.Scheme, "https", StringComparison.OrdinalIgnoreCase)
                        || !string.Equals(uri.Host, AppHost, StringComparison.OrdinalIgnoreCase))
                    {
                        return;
                    }
                    string p = uri.AbsolutePath;
                    if (p == "/Beatnest" || p == "/Beatnest/" || p == "/Beatnest/index.html")
                    {
                        MemoryStream ms = new MemoryStream(_htmlBytes, writable: false);
                        e.Response = env.CreateWebResourceResponse(
                            ms,
                            200,
                            "OK",
                            "Content-Type: text/html; charset=utf-8\r\nCache-Control: no-store"
                        );
                    }
                };
            }

            core.NavigationStarting += (_, e) =>
            {
                if (!e.IsUserInitiated && !IsAllowedInternalUrl(e.Uri))
                {
                    return;
                }
                if (!IsAllowedInternalUrl(e.Uri) && ShouldOpenExternally(e.Uri))
                {
                    e.Cancel = true;
                    OpenExternalUrl(e.Uri);
                }
            };

            core.NewWindowRequested += (_, e) =>
            {
                e.Handled = true;
                if (!string.IsNullOrEmpty(e.Uri))
                {
                    OpenExternalUrl(e.Uri);
                }
            };

            core.DocumentTitleChanged += (_, _) =>
            {
                string title = string.IsNullOrWhiteSpace(core.DocumentTitle)
                    ? "BEATNEST — ColorOS Glass Edition"
                    : core.DocumentTitle;
                Text = title;
                string trayTip = title.Length > 63 ? title.Substring(0, 60) + "..." : title;
                _trayIcon.Text = trayTip;
            };

            core.NavigationCompleted += async (_, e) =>
            {
                if (e.IsSuccess)
                {
                    await core.ExecuteScriptAsync(
                        "(function(){"
                        + "if(window.__bnWinHooked)return;"
                        + "window.__bnWinHooked=true;"
                        + "window.__bnWinCmd=function(cmd){"
                        + "  function clk(s){var el=document.querySelector(s);if(el){el.click();return true;}return false;}"
                        + "  if(cmd==='toggle'){if(!clk('#mini [data-act=\"toggle\"]')&&!clk('[data-act=\"toggle\"]'))clk('[data-act=\"play\"]');}"
                        + "  else if(cmd==='next'){if(!clk('#np [data-act=\"next\"]'))clk('[data-act=\"play\"]');}"
                        + "  else if(cmd==='prev'){if(!clk('#np [data-act=\"prev\"]'))clk('[data-act=\"play\"]');}"
                        + "};"
                        + "})();"
                    );
                }
            };

            _webView.Source = new Uri(AppUrl);
        }
        catch (Exception ex)
        {
            DialogResult res = MessageBox.Show(
                "BEATNEST requires Microsoft Edge WebView2 Runtime to run on Windows.\n\nDownload WebView2 Runtime now?\n\nDetails: " + ex.Message,
                "BEATNEST — Setup Required",
                MessageBoxButtons.YesNo,
                MessageBoxIcon.Information
            );
            if (res == DialogResult.Yes)
            {
                OpenExternalUrl("https://go.microsoft.com/fwlink/p/?LinkId=2124703");
            }
            Close();
        }
    }

    private void RunPlayerScript(string cmd)
    {
        if (_webView.CoreWebView2 == null) return;
        string safe = cmd.Replace("'", "");
        _ = _webView.CoreWebView2.ExecuteScriptAsync($"window.__bnWinCmd&&window.__bnWinCmd('{safe}');");
    }

    private static bool IsAllowedInternalUrl(string? url)
    {
        if (string.IsNullOrEmpty(url)) return true;
        if (!Uri.TryCreate(url, UriKind.Absolute, out Uri? uri)) return false;
        string host = uri.Host.ToLowerInvariant();
        if (host == AppHost
            || host == "accounts.google.com"
            || host == "exmmusic.firebaseapp.com"
            || host == "youtube.com"
            || host.EndsWith(".youtube.com")
            || host.EndsWith(".ytimg.com")
            || host.EndsWith(".googlevideo.com"))
        {
            return true;
        }
        return false;
    }

    private static bool ShouldOpenExternally(string? url)
    {
        if (string.IsNullOrEmpty(url)) return false;
        if (!Uri.TryCreate(url, UriKind.Absolute, out Uri? uri)) return false;
        string scheme = uri.Scheme.ToLowerInvariant();
        if (scheme != "http" && scheme != "https") return true;
        string host = uri.Host.ToLowerInvariant();
        if (host == "wa.me" || host == "api.whatsapp.com" || host.EndsWith(".whatsapp.com")) return true;
        if ((host == "www.youtube.com" || host == "m.youtube.com" || host == "youtu.be")
            && !url.Contains("/embed/", StringComparison.OrdinalIgnoreCase))
        {
            return true;
        }
        return !IsAllowedInternalUrl(url);
    }

    private static void OpenExternalUrl(string url)
    {
        try
        {
            Process.Start(new ProcessStartInfo(url) { UseShellExecute = true });
        }
        catch
        {
        }
    }

    private void OnMainFormClosing(object? sender, FormClosingEventArgs e)
    {
        if (!_exiting && e.CloseReason == CloseReason.UserClosing)
        {
            _exiting = true;
        }
        _trayIcon.Visible = false;
        _trayIcon.Dispose();
    }

    protected override void WndProc(ref Message m)
    {
        if (m.Msg == Program.WM_SHOW_BEATNEST)
        {
            RestoreWindow();
            return;
        }
        base.WndProc(ref m);
    }
}

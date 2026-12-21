using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;

internal sealed class OwnerWindow : IWin32Window
{
    public IntPtr Handle { get; private set; }
    public OwnerWindow(IntPtr handle) { Handle = handle; }
}

internal static class GaoCangDialog
{
    [DllImport("user32.dll")]
    private static extern IntPtr GetForegroundWindow();

    [DllImport("user32.dll")]
    private static extern bool SetProcessDpiAwarenessContext(IntPtr value);

    [DllImport("user32.dll")]
    private static extern bool SetProcessDPIAware();

    private static void EnableSharpDpi()
    {
        try
        {
            // DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 = -4
            if (!SetProcessDpiAwarenessContext(new IntPtr(-4)))
            {
                SetProcessDPIAware();
            }
        }
        catch
        {
            try { SetProcessDPIAware(); } catch { }
        }
    }

    private static string GetArg(string[] args, string key)
    {
        for (int i = 0; i < args.Length - 1; i++)
        {
            if (string.Equals(args[i], key, StringComparison.OrdinalIgnoreCase))
                return args[i + 1];
        }
        return null;
    }

    private static bool HasFlag(string[] args, string flag)
    {
        for (int i = 0; i < args.Length; i++)
        {
            if (string.Equals(args[i], flag, StringComparison.OrdinalIgnoreCase))
                return true;
        }
        return false;
    }

    private static void WriteLinesUtf8(params string[] lines)
    {
        using (var stdout = Console.OpenStandardOutput())
        using (var writer = new StreamWriter(stdout, new UTF8Encoding(false)))
        {
            foreach (var line in lines)
            {
                if (!string.IsNullOrEmpty(line))
                    writer.WriteLine(line);
            }
        }
    }

    [STAThread]
    private static int Main(string[] args)
    {
        EnableSharpDpi();
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);

        string mode = (GetArg(args, "--mode") ?? "open").ToLowerInvariant();
        string title = GetArg(args, "--title") ?? "";
        string initialDir = GetArg(args, "--dir");
        string filter = GetArg(args, "--filter");
        string fileName = GetArg(args, "--filename");
        string defaultExt = GetArg(args, "--ext");
        bool multi = HasFlag(args, "--multi");

        IntPtr ownerHwnd = GetForegroundWindow();
        IWin32Window owner = ownerHwnd != IntPtr.Zero ? new OwnerWindow(ownerHwnd) : null;

        if (mode == "save")
        {
            using (var dlg = new SaveFileDialog())
            {
                dlg.AutoUpgradeEnabled = true;
                dlg.OverwritePrompt = true;
                dlg.AddExtension = true;
                dlg.RestoreDirectory = false;
                if (!string.IsNullOrEmpty(title)) dlg.Title = title;
                if (!string.IsNullOrEmpty(initialDir) && Directory.Exists(initialDir)) dlg.InitialDirectory = initialDir;
                if (!string.IsNullOrEmpty(fileName)) dlg.FileName = fileName;
                if (!string.IsNullOrEmpty(defaultExt)) dlg.DefaultExt = defaultExt;
                if (!string.IsNullOrEmpty(filter)) dlg.Filter = filter;

                if (dlg.ShowDialog(owner) == DialogResult.OK && !string.IsNullOrEmpty(dlg.FileName))
                {
                    WriteLinesUtf8(dlg.FileName);
                    return 0;
                }
                return 1;
            }
        }

        if (mode == "folder")
        {
            using (var dlg = new OpenFileDialog())
            {
                dlg.AutoUpgradeEnabled = true;
                dlg.ValidateNames = false;
                dlg.CheckFileExists = false;
                dlg.CheckPathExists = true;
                dlg.Multiselect = false;
                dlg.RestoreDirectory = false;
                dlg.FileName = "选择此文件夹";
                dlg.Filter = "文件夹|*.this_is_a_folder";
                if (!string.IsNullOrEmpty(title)) dlg.Title = title;
                if (!string.IsNullOrEmpty(initialDir) && Directory.Exists(initialDir)) dlg.InitialDirectory = initialDir;

                if (dlg.ShowDialog(owner) == DialogResult.OK && !string.IsNullOrEmpty(dlg.FileName))
                {
                    string picked = Directory.Exists(dlg.FileName)
                        ? dlg.FileName
                        : Path.GetDirectoryName(dlg.FileName);
                    if (!string.IsNullOrEmpty(picked))
                    {
                        WriteLinesUtf8(picked);
                        return 0;
                    }
                }
                return 1;
            }
        }

        // Default: open single or multiple files
        using (var dlg = new OpenFileDialog())
        {
            dlg.AutoUpgradeEnabled = true;
            dlg.CheckFileExists = true;
            dlg.CheckPathExists = true;
            dlg.Multiselect = multi;
            dlg.RestoreDirectory = false;
            if (!string.IsNullOrEmpty(title)) dlg.Title = title;
            if (!string.IsNullOrEmpty(initialDir) && Directory.Exists(initialDir)) dlg.InitialDirectory = initialDir;
            if (!string.IsNullOrEmpty(filter)) dlg.Filter = filter;

            if (dlg.ShowDialog(owner) == DialogResult.OK)
            {
                if (multi && dlg.FileNames != null && dlg.FileNames.Length > 0)
                {
                    WriteLinesUtf8(dlg.FileNames);
                    return 0;
                }
                if (!string.IsNullOrEmpty(dlg.FileName))
                {
                    WriteLinesUtf8(dlg.FileName);
                    return 0;
                }
            }
            return 1;
        }
    }
}
